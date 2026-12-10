package org.springframework.samples.petclinic.rest.controller;

import java.util.UUID;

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
}
