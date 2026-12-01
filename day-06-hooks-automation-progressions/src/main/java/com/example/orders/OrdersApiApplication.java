package com.example.orders;

import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Day 6 tutorial: the Day 5 orders API (Steps 01-11) plus Okta hooks and API automation (Steps 12-17).
 * Every step is one commit on the progressions branch; see README.md for the full path.
 *
 * Step 16: with --app.mode=... the same jar runs an ops command (ops package) instead of the web server, then exits.
 */
@SpringBootApplication
public class OrdersApiApplication {

    public static void main(String[] args) {
        boolean command = Arrays.stream(args).anyMatch(a -> a.startsWith("--app.mode="));
        SpringApplication app = new SpringApplication(OrdersApiApplication.class);
        if (command) app.setWebApplicationType(WebApplicationType.NONE);
        ConfigurableApplicationContext ctx = app.run(args);
        if (command) System.exit(SpringApplication.exit(ctx));
    }
}
