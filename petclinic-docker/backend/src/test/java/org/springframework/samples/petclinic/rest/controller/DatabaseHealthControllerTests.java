package org.springframework.samples.petclinic.rest.controller;

import java.util.UUID;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.samples.petclinic.rest.controller.v1.DatabaseHealthController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DatabaseHealthControllerTests {

    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE owners (id INT PRIMARY KEY, first_name VARCHAR(100))");
        mvc = MockMvcBuilders.standaloneSetup(new DatabaseHealthController(source)).build();
    }

    @Test
    void emptyTableIsHealthy() throws Exception {
        // 재구축 직후 보호자가 0명이어도 DB 조회 자체는 정상이다.
        mvc.perform(get("/api/health/database"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(content().string("PETCLINIC_DB_OK"));
    }

    @Test
    void recordsAreNotDisclosedOrChanged() throws Exception {
        jdbc.update("INSERT INTO owners VALUES (1, 'private-owner-name')");
        mvc.perform(get("/api/health/database"))
            .andExpect(status().isOk()).andExpect(content().string("PETCLINIC_DB_OK"));
        org.junit.jupiter.api.Assertions.assertEquals("private-owner-name",
            jdbc.queryForObject("SELECT first_name FROM owners WHERE id = 1", String.class));
    }

    @Test
    void failureAfterSuccessIsNotCachedAndDoesNotLeakException() throws Exception {
        mvc.perform(get("/api/health/database")).andExpect(status().isOk());
        jdbc.execute("DROP TABLE owners");
        mvc.perform(get("/api/health/database"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(content().string("PETCLINIC_DB_UNAVAILABLE"));
    }
    @Test
    void concurrentProbesDoNotConsumeMoreClinicalConnectionsAndRecover() throws Exception {
        var source = mock(DataSource.class);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(source.getConnection()).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("검사 종료 대기 시간 초과");
            }
            throw new SQLTransientConnectionException("private-db-address-and-password");
        });
        var controller = new DatabaseHealthController(source);
        var worker = Executors.newSingleThreadExecutor();
        try {
            var first = worker.submit(controller::database);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            // 첫 요청이 연결을 기다리는 중이어도 다음 요청은 추가 연결을 요청하지 않는다.
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, controller.database().getStatusCode());
            verify(source, times(1)).getConnection();
            release.countDown();
            assertEquals("PETCLINIC_DB_UNAVAILABLE", first.get(5, TimeUnit.SECONDS).getBody());
            // 예외 이후에도 검사 허용권을 반납해 다음 검사가 다시 DB를 확인한다.
            controller.database();
            verify(source, times(2)).getConnection();
        }
        finally {
            release.countDown();
            worker.shutdownNow();
        }
    }

}
