package com.railreserve;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
	    "spring.flyway.enabled=false",
	    "security.jwt.secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
	})
class RailreserveApplicationTests {

    @Test
    void contextLoads() {
    }
}