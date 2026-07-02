package kz.roadmonitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.client.RestClient;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class RoadMonitorApplication {

    public static void main(String[] args) {
        SpringApplication.run(RoadMonitorApplication.class, args);
    }

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }
}
