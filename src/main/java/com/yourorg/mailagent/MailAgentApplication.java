package com.yourorg.mailagent;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 应用启动入口，负责初始化 Spring 容器。 */
@SpringBootApplication
@EnableScheduling
public class MailAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(MailAgentApplication.class, args);
    }

    @Bean
    CommandLineRunner startupBanner() {
        return args -> System.out.println("Mail Agent is initialized");
    }
}
