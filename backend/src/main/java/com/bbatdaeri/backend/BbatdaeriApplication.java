package com.bbatdaeri.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class BbatdaeriApplication {

    public static void main(String[] args) {
        SpringApplication.run(BbatdaeriApplication.class, args);
    }
}
