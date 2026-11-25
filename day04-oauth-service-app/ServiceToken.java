// Day 4 - Lab 4.1 (Java 17+, JDK only, no dependencies): Client Credentials + private_key_jwt.
//   export OKTA_DOMAIN=https://{yourOktaDomain} OKTA_CLIENT_ID=... OKTA_KEY_ID=... OKTA_PRIVATE_KEY_FILE=private-key.pem
//   export OKTA_SCOPES="okta.users.read okta.groups.read"
//   java ServiceToken.java          (prints the access token on stdout)
// The key file must be PKCS#8 PEM ("BEGIN PRIVATE KEY"). Convert a PKCS#1 key with:
//   openssl pkcs8 -topk8 -nocrypt -in rsa-key.pem -out private-key.pem
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ServiceToken {
    static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    public static void main(String[] args) throws Exception {
        String org = System.getenv("OKTA_DOMAIN"), clientId = System.getenv("OKTA_CLIENT_ID");
        String kid = System.getenv("OKTA_KEY_ID");
        String scopes = System.getenv().getOrDefault("OKTA_SCOPES", "okta.users.read");
        String tokenUrl = org + "/oauth2/v1/token";

        String pem = Files.readString(Path.of(System.getenv("OKTA_PRIVATE_KEY_FILE")))
            .replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "").replaceAll("\\s", "");
        PrivateKey key = KeyFactory.getInstance("RSA")
            .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));

        long now = Instant.now().getEpochSecond();
        String header = "{\"alg\":\"RS256\",\"kid\":\"" + kid + "\"}";
        String payload = String.format("{\"iss\":\"%s\",\"sub\":\"%s\",\"aud\":\"%s\",\"iat\":%d,\"exp\":%d,\"jti\":\"%s\"}",
            clientId, clientId, tokenUrl, now, now + 300, UUID.randomUUID());
        String signingInput = B64.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
            + B64.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        Signature rs256 = Signature.getInstance("SHA256withRSA");
        rs256.initSign(key);
        rs256.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        String assertion = signingInput + "." + B64.encodeToString(rs256.sign());

        Map<String, String> form = Map.of(
            "grant_type", "client_credentials",
            "scope", scopes,
            "client_assertion_type", "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
            "client_assertion", assertion);
        String body = form.entrySet().stream()
            .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
        HttpResponse<String> res = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI.create(tokenUrl))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            System.err.println("Token request failed (" + res.statusCode() + "): " + res.body());
            System.exit(1);
        }
        Matcher m = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"").matcher(res.body());
        if (!m.find()) throw new IllegalStateException("No access_token in " + res.body());
        System.out.println(m.group(1));
    }
}
