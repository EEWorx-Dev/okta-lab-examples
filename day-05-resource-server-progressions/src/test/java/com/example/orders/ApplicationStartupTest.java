package com.example.orders;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.util.ClassUtils;

/**
 * Step 03: starts the REAL app (embedded Tomcat, real JwtDecoder bean, nothing mocked) so a broken dependency or
 * missing JwtDecoder fails the build instead of failing at `mvn spring-boot:run`. The issuer is unreachable on
 * purpose: the decoder only contacts Okta when the first token arrives.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://127.0.0.1:9/oauth2/ausTEST",
    "spring.security.oauth2.resourceserver.jwt.audiences=api://orders"
})
class ApplicationStartupTest {

    @LocalServerPort int port;
    @Autowired JwtDecoder jwtDecoder;

    @Test
    void contextLoadsWithARealJwtDecoderAndNoOktaStarter() {
        assertThat(jwtDecoder).isNotNull();
        assertThat(ClassUtils.isPresent("com.okta.spring.boot.oauth.OktaOAuth2ResourceServerAutoConfig", null))
            .as("okta-spring-boot-starter 3.x is built for Boot 3; keep it off the classpath").isFalse();
    }

    @Test
    void realHttpHealthIsOpenAndApiNeedsAToken() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        assertThat(client.send(get("/healthz"), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
        HttpResponse<Void> orders = client.send(get("/api/orders"), HttpResponse.BodyHandlers.discarding());
        assertThat(orders.statusCode()).isEqualTo(401);
        assertThat(orders.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(v -> assertThat(v).contains("Bearer"));
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
    }
}
