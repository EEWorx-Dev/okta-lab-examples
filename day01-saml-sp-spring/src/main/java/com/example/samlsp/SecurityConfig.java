package com.example.samlsp;

import jakarta.servlet.http.HttpServletRequest;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.saml2.core.Saml2X509Credential;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml5AuthenticationProvider;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml5AuthenticationProvider.AssertionValidator;
import org.springframework.security.saml2.provider.service.metadata.OpenSaml5MetadataResolver;
import org.springframework.security.saml2.provider.service.metadata.RequestMatcherMetadataResponseResolver;
import org.springframework.security.saml2.provider.service.metadata.Saml2MetadataResponseResolver;
import org.springframework.security.saml2.provider.service.registration.InMemoryRelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistration;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrationRepository;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistrations;
import org.springframework.security.saml2.provider.service.web.DefaultRelyingPartyRegistrationResolver;
import org.springframework.security.saml2.provider.service.web.RelyingPartyRegistrationResolver;
import org.springframework.security.saml2.provider.service.web.authentication.OpenSaml5AuthenticationRequestResolver;
import org.springframework.security.saml2.provider.service.web.authentication.Saml2AuthenticationRequestResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.util.StringUtils;

// Teaching notes: this is the file to walk through in class.
// 1. RelyingPartyRegistration is the SP + IdP pair (entity ID, ACS, Okta metadata).
// 2. Spring's defaults are /login/saml2/sso/{registrationId} and
//    /saml2/service-provider-metadata/{registrationId}. We override both so this app
//    presents the same ACS and Audience as the Node SP (day01-saml-sp).
// 3. {baseUrl} in those URLs is filled from the request (APP_BASE_URL filter or X-Forwarded-*).
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String REGISTRATION_ID = "okta";
    public static final String ACS_PATH = "/saml/acs";
    public static final String METADATA_PATH = "/saml/metadata";
    public static final String LOGIN_PATH = "/saml/login";
    public static final String SLO_PATH = "/saml/slo";

    @Bean
    boolean idpConfigured(@Value("${app.idp.metadata-url:}") String metadataUrl,
                          @Value("${app.idp.metadata-file:}") String metadataFile,
                          @Value("${app.idp.sso-url:}") String ssoUrl) {
        return StringUtils.hasText(metadataUrl) || StringUtils.hasText(metadataFile) || StringUtils.hasText(ssoUrl);
    }

    @Bean
    RelyingPartyRegistrationRepository relyingPartyRegistrations(
            @Value("${app.base-url:}") String baseUrl,
            @Value("${app.entity-id:}") String entityId,
            @Value("${app.idp.metadata-url:}") String metadataUrl,
            @Value("${app.idp.metadata-file:}") String metadataFile,
            @Value("${app.idp.entity-id:}") String idpEntityId,
            @Value("${app.idp.sso-url:}") String idpSsoUrl,
            @Value("${app.idp.slo-url:}") String idpSloUrl,
            @Value("${app.idp.cert:}") String idpCertPem,
            @Value("${app.sp.key-file:}") String spKeyFile,
            @Value("${app.sp.cert-file:}") String spCertFile) {

        RelyingPartyRegistration.Builder builder = loadAssertingParty(metadataUrl, metadataFile,
                idpEntityId, idpSsoUrl, idpSloUrl, idpCertPem);

        String resolvedEntityId = StringUtils.hasText(entityId) ? entityId : "{baseUrl}" + METADATA_PATH;
        builder.entityId(resolvedEntityId)
                .assertionConsumerServiceLocation("{baseUrl}" + ACS_PATH)
                .nameIdFormat("urn:oasis:names:tc:SAML:1.1:nameid-format:emailAddress");

        if (StringUtils.hasText(spKeyFile) && StringUtils.hasText(spCertFile)) {
            RSAPrivateKey key = readPrivateKey(spKeyFile);
            X509Certificate cert = readCertificate(new FileSystemResource(spCertFile));
            builder.signingX509Credentials(c -> c.add(Saml2X509Credential.signing(key, cert)))
                    .decryptionX509Credentials(c -> c.add(Saml2X509Credential.decryption(key, cert)))
                    .authnRequestsSigned(true)
                    .singleLogoutServiceLocation("{baseUrl}" + SLO_PATH);
        }

        System.out.println("SAML SP registration loaded; public base URL: "
                + (StringUtils.hasText(baseUrl) ? baseUrl : "(from X-Forwarded-* headers or the request)"));
        if (StringUtils.hasText(baseUrl)) {
            String entity = StringUtils.hasText(entityId) ? entityId : baseUrl.replaceAll("/+$", "") + METADATA_PATH;
            System.out.println("  ACS " + baseUrl.replaceAll("/+$", "") + ACS_PATH + "  Audience " + entity);
        }
        return new InMemoryRelyingPartyRegistrationRepository(builder.build());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            RelyingPartyRegistrationRepository registrations,
                                            OpenSaml5AuthenticationProvider samlAuthenticationProvider,
                                            @Value("${app.sp.key-file:}") String spKeyFile) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/healthz", "/error",
                                ACS_PATH, METADATA_PATH, LOGIN_PATH, LOGIN_PATH + "/**", SLO_PATH).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/")))
                .saml2Login(saml2 -> saml2
                        .loginProcessingUrl(ACS_PATH)
                        .loginPage("/")
                        .defaultSuccessUrl("/profile", true)
                        .failureUrl("/?error=saml")
                        .authenticationManager(new ProviderManager(samlAuthenticationProvider)))
                .saml2Metadata(meta -> meta.metadataUrl(METADATA_PATH))
                .logout(logout -> logout.logoutUrl("/logout").logoutSuccessUrl("/"));

        // SAML Single Logout needs a signing key (Okta requires signed LogoutRequests). Without
        // SP_KEY_FILE, /logout only clears the local session — see the README.
        if (StringUtils.hasText(spKeyFile)) {
            http.saml2Logout(slo -> slo
                    .logoutRequest(req -> req.logoutUrl(SLO_PATH))
                    .logoutResponse(res -> res.logoutUrl(SLO_PATH)));
        }
        return http.build();
    }

    // 2-minute clock skew, same as the Node SP (acceptedClockSkewMs: 120000).
    @Bean
    OpenSaml5AuthenticationProvider samlAuthenticationProvider() {
        OpenSaml5AuthenticationProvider provider = new OpenSaml5AuthenticationProvider();
        provider.setAssertionValidator(AssertionValidator.builder()
                .clockSkew(Duration.ofMinutes(2))
                .build());
        return provider;
    }

    // GET /saml/login starts SP-initiated SSO (the Node app uses the same path). No {registrationId}
    // in the URL: this lab has one IdP, so we always resolve the "okta" registration.
    @Bean
    Saml2AuthenticationRequestResolver authenticationRequestResolver(RelyingPartyRegistrationRepository registrations) {
        RelyingPartyRegistrationResolver resolver = defaultingResolver(registrations);
        OpenSaml5AuthenticationRequestResolver requests = new OpenSaml5AuthenticationRequestResolver(resolver);
        requests.setRequestMatcher(PathPatternRequestMatcher.pathPattern(LOGIN_PATH));
        // Okta is happier without a RequestedAuthnContext (the Node SP sets disableRequestedAuthnContext).
        requests.setAuthnRequestCustomizer(context -> context.getAuthnRequest().setRequestedAuthnContext(null));
        return requests;
    }

    // GET /saml/metadata has no {registrationId} either; always publish the "okta" registration.
    @Bean
    Saml2MetadataResponseResolver metadataResponseResolver(RelyingPartyRegistrationRepository registrations) {
        RequestMatcherMetadataResponseResolver metadata =
                new RequestMatcherMetadataResponseResolver(registrations, new OpenSaml5MetadataResolver());
        metadata.setRequestMatcher(PathPatternRequestMatcher.pathPattern(METADATA_PATH));
        return metadata;
    }

    static RelyingPartyRegistrationResolver defaultingResolver(RelyingPartyRegistrationRepository registrations) {
        DefaultRelyingPartyRegistrationResolver delegate = new DefaultRelyingPartyRegistrationResolver(registrations);
        return (HttpServletRequest request, String registrationId) ->
                delegate.resolve(request, StringUtils.hasText(registrationId) ? registrationId : REGISTRATION_ID);
    }

    private static RelyingPartyRegistration.Builder loadAssertingParty(
            String metadataUrl, String metadataFile, String idpEntityId, String idpSsoUrl,
            String idpSloUrl, String idpCertPem) {
        try {
            if (StringUtils.hasText(metadataUrl)) {
                System.out.println("Loading IdP metadata from " + metadataUrl);
                return RelyingPartyRegistrations.fromMetadataLocation(metadataUrl).registrationId(REGISTRATION_ID);
            }
            if (StringUtils.hasText(metadataFile)) {
                System.out.println("Loading IdP metadata from file " + metadataFile);
                try (InputStream in = Files.newInputStream(Path.of(metadataFile))) {
                    return RelyingPartyRegistrations.fromMetadata(in).registrationId(REGISTRATION_ID);
                }
            }
            if (StringUtils.hasText(idpSsoUrl) && StringUtils.hasText(idpCertPem)) {
                X509Certificate cert = readCertificatePem(idpCertPem);
                return RelyingPartyRegistration.withRegistrationId(REGISTRATION_ID)
                        .assertingPartyMetadata(party -> {
                            party.entityId(StringUtils.hasText(idpEntityId) ? idpEntityId : idpSsoUrl)
                                    .singleSignOnServiceLocation(idpSsoUrl)
                                    .wantAuthnRequestsSigned(false)
                                    .verificationX509Credentials(c -> c.add(Saml2X509Credential.verification(cert)));
                            if (StringUtils.hasText(idpSloUrl)) {
                                party.singleLogoutServiceLocation(idpSloUrl);
                            }
                        });
            }
        } catch (Exception e) {
            System.err.println("IdP metadata not loaded: " + e.getMessage());
        }
        // Placeholder so /saml/metadata and /healthz still work before OKTA_SAML_METADATA_URL is set.
        System.err.println("No IdP configured: set OKTA_SAML_METADATA_URL (Okta app > Sign On > Metadata URL)");
        X509Certificate placeholder = readCertificate(new ClassPathResource("placeholder-idp.crt"));
        return RelyingPartyRegistration.withRegistrationId(REGISTRATION_ID)
                .assertingPartyMetadata(party -> party
                        .entityId("urn:okta-lab:idp-not-configured")
                        .singleSignOnServiceLocation("http://localhost/idp-not-configured")
                        .wantAuthnRequestsSigned(false)
                        .verificationX509Credentials(c -> c.add(Saml2X509Credential.verification(placeholder))));
    }

    private static RSAPrivateKey readPrivateKey(String path) {
        try (InputStream in = new FileSystemResource(path).getInputStream()) {
            return RsaKeyConverters.pkcs8().convert(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read SP private key " + path + " (need PKCS#8 PEM)", e);
        }
    }

    private static X509Certificate readCertificate(Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read X.509 certificate from " + resource, e);
        }
    }

    private static X509Certificate readCertificatePem(String pemOrBody) {
        String body = pemOrBody.replace("-----BEGIN CERTIFICATE-----", "")
                .replace("-----END CERTIFICATE-----", "")
                .replaceAll("\\s+", "");
        String pem = "-----BEGIN CERTIFICATE-----\n" + body + "\n-----END CERTIFICATE-----\n";
        try (InputStream in = new java.io.ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII))) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot parse IDP_CERT", e);
        }
    }
}
