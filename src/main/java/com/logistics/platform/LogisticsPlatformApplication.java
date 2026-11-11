package com.logistics.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import com.logistics.platform.config.DatabaseInitializer;

@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients
@EnableJpaAuditing
public class LogisticsPlatformApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(LogisticsPlatformApplication.class);
        app.addInitializers(new DatabaseInitializer());
        app.run(args);
    }
}
