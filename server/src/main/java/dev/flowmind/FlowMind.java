package dev.flowmind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
public class FlowMind {
    public static void main(String[] args) {
        SpringApplication.run(FlowMind.class, args);
    }
}
