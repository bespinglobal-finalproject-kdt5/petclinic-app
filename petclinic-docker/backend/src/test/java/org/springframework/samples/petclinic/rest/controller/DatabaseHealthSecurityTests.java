package org.springframework.samples.petclinic.rest.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "petclinic.security.enable=true")
class DatabaseHealthSecurityTests {

    @Autowired
    private WebApplicationContext context;

    @Test
    void onlyHealthGetIsPublicWhenAuthenticationIsEnabled() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/petclinic/api/health/database").contextPath("/petclinic"))
            .andExpect(status().isOk()).andExpect(content().string("PETCLINIC_DB_OK"));
        // 상태 확인을 공개해도 기존 진료 API의 인증은 해제되지 않아야 한다.
        mvc.perform(get("/petclinic/api/owners").contextPath("/petclinic"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/petclinic/api/health/database").contextPath("/petclinic"))
            .andExpect(status().isUnauthorized());
    }
}
