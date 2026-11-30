package com.clerk.backend_api.helpers.security.token_verifiers.impl;

import com.clerk.backend_api.helpers.security.models.TokenVerificationErrorReason;
import com.clerk.backend_api.helpers.security.models.TokenVerificationException;
import com.clerk.backend_api.helpers.security.models.TokenVerificationResponse;
import com.clerk.backend_api.helpers.security.models.VerifyTokenOptions;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureAlgorithm;
import java.math.BigInteger;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class JwtSessionTokenVerifierTest {

    private Key privateKey;
    private RSAPublicKey publicKey;
    private String pemPublicKey;
    private PrivateKey ecPrivateKey;
    private ECPublicKey ecPublicKey;
    private String ecPemPublicKey;
    private HttpClient mockHttpClient;
    private HttpResponse<String> mockHttpResponse;
    private AutoCloseable mocks;

    @BeforeEach
    void setUp() throws Exception {

        mocks = MockitoAnnotations.openMocks(this);
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(2048);
        KeyPair keyPair = keyPairGenerator.generateKeyPair();
        privateKey = keyPair.getPrivate();
        publicKey = (RSAPublicKey) keyPair.getPublic();

        byte[] encoded = publicKey.getEncoded();
        String base64Encoded = Base64.getEncoder().encodeToString(encoded);
        pemPublicKey = "-----BEGIN PUBLIC KEY-----\n" + base64Encoded + "\n-----END PUBLIC KEY-----";

        KeyPairGenerator ecKeyPairGenerator = KeyPairGenerator.getInstance("EC");
        ecKeyPairGenerator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair ecKeyPair = ecKeyPairGenerator.generateKeyPair();
        ecPrivateKey = ecKeyPair.getPrivate();
        ecPublicKey = (ECPublicKey) ecKeyPair.getPublic();
        ecPemPublicKey = toPem(ecPublicKey);

        mockHttpClient = mock(HttpClient.class);
        mockHttpResponse = mock(HttpResponse.class);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (mocks != null) {
            mocks.close();
        }
    }

    @Test
    void verify_WithValidTokenAndLocalKey_ShouldReturnClaims() throws Exception {
        // Arrange
        String subject = "user_123";
        String issuer = "https://clerk.test";
        Date issuedAt = new Date();
        Date expiration = Date.from(Instant.now().plus(1, ChronoUnit.HOURS));

        String token = createToken(subject, issuer, issuedAt, expiration, null);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act
        TokenVerificationResponse<Claims> result = JwtSessionTokenVerifier.verify(token, options);

        // Assert
        assertNotNull(result);
        Claims claims = result.payload();
        assertEquals(subject, claims.getSubject());
        assertEquals(issuer, claims.getIssuer());
        assertEquals(issuedAt.getTime() / 1000, claims.getIssuedAt().getTime() / 1000); // Compare seconds
    }

    @Test
    void verify_WithValidTokenAndRemoteKey_ShouldReturnClaims() throws Exception {
        // Arrange
        String subject = "user_123";
        String kid = "key_123";
        String token = createTokenWithKid(subject, kid);

        String jwksResponse = createJwksResponse(kid, publicKey);

        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.body()).thenReturn(jwksResponse);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);

        VerifyTokenOptions options = VerifyTokenOptions
            .secretKey("sk_test_123")
            .apiUrl("https://api.clerk.test")
            .apiVersion("v1")
            .build();

        // Act
        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            TokenVerificationResponse<Claims> result = JwtSessionTokenVerifier.verify(token, options);

            // Assert
            assertNotNull(result);
            assertEquals(subject, result.payload().getSubject());
        }
    }

    @Test
    void verify_WithExpiredToken_ShouldThrowTokenExpiredException() {
        // Arrange
        Date expiration = Date.from(Instant.now().minus(1, ChronoUnit.HOURS));
        String token = createToken("user_123", "https://clerk.test", new Date(), expiration, null);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_EXPIRED, exception.reason());
    }

    @Test
    void verify_WithTokenNotActiveYet_ShouldThrowPrematureException() {
        // Arrange
        Date notBefore = Date.from(Instant.now().plus(1, ChronoUnit.HOURS));
        Date expiration = Date.from(Instant.now().plus(2, ChronoUnit.HOURS));

        JwtBuilder builder = Jwts.builder()
            .subject("user_123")
            .issuer("https://clerk.test")
            .issuedAt(new Date())
            .expiration(expiration)
            .notBefore(notBefore)
            .signWith(privateKey);

        String token = builder.compact();

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_NOT_ACTIVE_YET, exception.reason());
    }

    @Test
    void verify_WithInvalidSignature_ShouldThrowTokenInvalidException() throws Exception {
        // Arrange
        KeyPair differentKeyPair = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        String token = createTokenWithDifferentKey(differentKeyPair.getPrivate());

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
    }

    @Test
    void verify_WithInvalidAudience_ShouldThrowTokenInvalidException() {
        // Arrange
        String token = createToken("user_123", "https://clerk.test", new Date(),
            Date.from(Instant.now().plus(1, ChronoUnit.HOURS)), "wrong_audience");

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .audience("correct_audience")
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
    }

    @Test
    void verify_WithInvalidAuthorizedParties_ShouldThrowException() {
        // Arrange
        Map<String, Object> customClaims = new HashMap<>();
        customClaims.put("azp", "invalid_party");

        String token = createTokenWithCustomClaims(customClaims);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .authorizedParties(List.of("valid_party"))
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID_AUTHORIZED_PARTIES, exception.reason());
    }

    @Test
    void verify_WithValidAuthorizedParties_ShouldSucceed() throws Exception {
        // Arrange
        Map<String, Object> customClaims = new HashMap<>();
        customClaims.put("azp", "valid_party");

        String token = createTokenWithCustomClaims(customClaims);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .authorizedParties(List.of("valid_party", "another_party"))
            .build();

        // Act
        TokenVerificationResponse<Claims> result = JwtSessionTokenVerifier.verify(token, options);

        // Assert
        assertNotNull(result);
        assertEquals("user_123", result.payload().getSubject());
    }

    @Test
    void verify_WithFutureIssuedAt_ShouldThrowException() {
        // Arrange
        Date futureIssuedAt = Date.from(Instant.now().plus(1, ChronoUnit.HOURS));
        String token = createToken("user_123", "https://clerk.test", futureIssuedAt,
            Date.from(Instant.now().plus(2, ChronoUnit.HOURS)), null);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_IAT_IN_THE_FUTURE, exception.reason());
    }

    @Test
    void verify_WithVersion2TokenAndOrgClaims_ShouldExtractOrgInfo() throws Exception {
        // Arrange
        Map<String, Object> orgClaims = new HashMap<>();
        orgClaims.put("id", "org_123");
        orgClaims.put("slg", "test-org");
        orgClaims.put("rol", "admin");
        orgClaims.put("per", "read,write,delete");
        orgClaims.put("fpm", "7,3");

        Map<String, Object> customClaims = new HashMap<>();
        customClaims.put("v", "2");
        customClaims.put("o", orgClaims);
        customClaims.put("fea", "o:users,o:billing");

        String token = createTokenWithCustomClaims(customClaims);

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(pemPublicKey)
            .build();

        // Act
        TokenVerificationResponse<Claims> result = JwtSessionTokenVerifier.verify(token, options);

        // Assert
        assertNotNull(result);
        Claims claims = result.payload();
        assertEquals("org_123", claims.get("org_id"));
        assertEquals("test-org", claims.get("org_slug"));
        assertEquals("admin", claims.get("org_role"));

        @SuppressWarnings("unchecked")
        List<String> orgPermissions = (List<String>) claims.get("org_permissions");
        assertNotNull(orgPermissions);
        assertTrue(orgPermissions.contains("org:users:read"));
        assertTrue(orgPermissions.contains("org:users:write"));
        assertTrue(orgPermissions.contains("org:users:delete"));
        assertTrue(orgPermissions.contains("org:billing:read"));
        assertTrue(orgPermissions.contains("org:billing:write"));
    }

    @Test
    void verify_WithInvalidPemKey_ShouldThrowException() {
        // Arrange
        String invalidPemKey = "-----BEGIN PUBLIC KEY-----\nINVALID_KEY\n-----END PUBLIC KEY-----";
        String token = "dummy.token.here";

        VerifyTokenOptions options = VerifyTokenOptions
            .jwtKey(invalidPemKey)
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.JWK_LOCAL_INVALID, exception.reason());
    }

    @Test
    void verify_WithMissingSecretKey_ShouldThrowException() {
        // Arrange
        String token = "header.payload.signature";

        VerifyTokenOptions options = new VerifyTokenOptions.Builder()
            .apiUrl("https://api.clerk.test")
            .apiVersion("v1")
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(token, options)
        );
        assertEquals(TokenVerificationErrorReason.SECRET_KEY_MISSING, exception.reason());
    }

    @Test
    void verify_WithHttpError_ShouldThrowException() throws Exception {
        // Arrange
        String kid = "key_123";
        String token = createTokenWithKid("user_123", kid);

        when(mockHttpResponse.statusCode()).thenReturn(401);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);

        VerifyTokenOptions options = VerifyTokenOptions
            .secretKey("sk_test_123")
            .apiUrl("https://api.clerk.test")
            .apiVersion("v1")
            .build();

        // Act & Assert
        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            TokenVerificationException exception = assertThrows(
                TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(token, options)
            );
            assertEquals(TokenVerificationErrorReason.JWK_FAILED_TO_LOAD, exception.reason());
        }
    }

    @Test
    void verify_WithKidMismatch_ShouldThrowException() throws Exception {
        // Arrange
        String kid = "key_123";
        String token = createTokenWithKid("user_123", kid);

        String jwksResponse = createJwksResponse("different_key_456", publicKey);

        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.body()).thenReturn(jwksResponse);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);

        VerifyTokenOptions options = VerifyTokenOptions
            .secretKey("sk_test_123")
            .apiUrl("https://api.clerk.test")
            .apiVersion("v1")
            .build();

        // Act & Assert
        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            TokenVerificationException exception = assertThrows(
                TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(token, options)
            );
            assertEquals(TokenVerificationErrorReason.JWK_KID_MISMATCH, exception.reason());
        }
    }

    @Test
    void verify_WithInvalidTokenFormat_ShouldThrowException() {
        // Arrange
        String invalidToken = "invalid.token";

        VerifyTokenOptions options = VerifyTokenOptions
            .secretKey("sk_test_123")
            .apiUrl("https://api.clerk.test")
            .apiVersion("v1")
            .build();

        // Act & Assert
        TokenVerificationException exception = assertThrows(
            TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(invalidToken, options)
        );
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
    }

    @Test
    void verify_WithDifferentRemoteOptions_ShouldResolveKeysSeparately() throws Exception {
        VerifyTokenOptions original = VerifyTokenOptions.secretKey("sk_test_first")
            .apiUrl("https://api.clerk.test").build();
        List<VerifyTokenOptions> alternatives = List.of(
            VerifyTokenOptions.secretKey("sk_test_second").apiUrl("https://api.clerk.test").build(),
            VerifyTokenOptions.secretKey("sk_test_first").apiUrl("https://other.clerk.test").build(),
            VerifyTokenOptions.secretKey("sk_test_first").apiUrl("https://api.clerk.test").apiVersion("v2").build()
        );

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            for (VerifyTokenOptions alternative : alternatives) {
                String kid = UUID.randomUUID().toString();
                String token = createTokenWithKid("user_123", kid);
                when(mockHttpResponse.statusCode()).thenReturn(200);
                when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                    .thenAnswer(invocation -> {
                        HttpRequest request = invocation.getArgument(0);
                        boolean matches = request.uri().toString().equals("https://api.clerk.test/v1/jwks")
                            && request.headers().firstValue("Authorization").orElse("").equals("Bearer sk_test_first");
                        when(mockHttpResponse.body()).thenReturn(matches ? createJwksResponse(kid, publicKey) : "{\"keys\":[]}");
                        return mockHttpResponse;
                    });

                TokenVerificationException cold = assertThrows(TokenVerificationException.class,
                    () -> JwtSessionTokenVerifier.verify(token, alternative));
                assertEquals(TokenVerificationErrorReason.JWK_KID_MISMATCH, cold.reason());
                assertEquals("user_123", JwtSessionTokenVerifier.verify(token, original).payload().getSubject());
                TokenVerificationException warm = assertThrows(TokenVerificationException.class,
                    () -> JwtSessionTokenVerifier.verify(token, alternative));
                assertEquals(TokenVerificationErrorReason.JWK_KID_MISMATCH, warm.reason());
                assertEquals("user_123", JwtSessionTokenVerifier.verify(token, original).payload().getSubject());
            }
        }
    }

    @Test
    void verify_WithCachedRemoteKey_ShouldAvoidRepeatedRequests() throws Exception {
        String kid = UUID.randomUUID().toString();
        String token = createTokenWithKid("user_123", kid);
        VerifyTokenOptions options = VerifyTokenOptions.secretKey("sk_test_123").build();
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.body()).thenReturn(createJwksResponse(kid, publicKey));
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, options).payload().getSubject());
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, options).payload().getSubject());
            verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_WithMatchingKeyIds_ShouldResolveKeysPerConfiguration() throws Exception {
        String kid = UUID.randomUUID().toString();
        String token = createTokenWithKid("user_123", kid);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair otherKey = generator.generateKeyPair();
        String otherToken = Jwts.builder().header().keyId(kid).and()
            .subject("user_456").expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(otherKey.getPrivate()).compact();
        VerifyTokenOptions original = VerifyTokenOptions.secretKey("sk_test_first").build();
        VerifyTokenOptions changed = VerifyTokenOptions.secretKey("sk_test_second").build();
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenAnswer(invocation -> {
                HttpRequest request = invocation.getArgument(0);
                RSAPublicKey key = request.headers().firstValue("Authorization").orElse("").equals("Bearer sk_test_first")
                    ? publicKey : (RSAPublicKey) otherKey.getPublic();
                when(mockHttpResponse.body()).thenReturn(createJwksResponse(kid, key));
                return mockHttpResponse;
            });

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, original).payload().getSubject());
            assertEquals("user_456", JwtSessionTokenVerifier.verify(otherToken, changed).payload().getSubject());
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, original).payload().getSubject());
            TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(token, changed));
            assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
            verify(mockHttpClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_WithSkipJwksCache_ShouldBypassReadsAndWrites() throws Exception {
        String kid = UUID.randomUUID().toString();
        String token = createTokenWithKid("user_123", kid);
        VerifyTokenOptions cached = VerifyTokenOptions.secretKey("sk_test_123").build();
        VerifyTokenOptions uncached = VerifyTokenOptions.secretKey("sk_test_123").skipJwksCache(true).build();
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.body()).thenReturn(createJwksResponse(kid, publicKey));
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, uncached).payload().getSubject());
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, cached).payload().getSubject());
            assertEquals("user_123", JwtSessionTokenVerifier.verify(token, uncached).payload().getSubject());
            verify(mockHttpClient, times(3)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    // ES256 (ECDSA P-256) session tokens.
    // Clerk instances can sign session tokens with a P-256 key whose kid is composite
    // ("ins_<id>:<key id>"), while the instance RSA key (kid "ins_<id>") keeps working.

    @Test
    void verify_Es256_WithLocalEcPem_ShouldReturnClaims() throws Exception {
        // GIVEN an ES256 token and the instance's P-256 SPKI PEM as jwtKey
        String token = createSignedToken("user_123", compositeKid(), ecPrivateKey, Jwts.SIG.ES256);
        VerifyTokenOptions options = VerifyTokenOptions.jwtKey(ecPemPublicKey).build();

        // WHEN / THEN it verifies networklessly
        assertEquals("user_123", JwtSessionTokenVerifier.verify(token, options).payload().getSubject());
    }

    @Test
    void verify_Es256_WithRemoteEcJwkAndCompositeKid_ShouldReturnClaims() throws Exception {
        // GIVEN a JWKS holding the instance RSA key and its P-256 key under a composite kid
        String rsaKid = "ins_" + UUID.randomUUID();
        String ecKid = rsaKid + ":ik_" + UUID.randomUUID();
        stubJwks(new AtomicReference<>(jwks(rsaJwk(rsaKid, publicKey, "RS256"), ecJwk(ecKid, ecPublicKey))));
        VerifyTokenOptions options = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();

        String es256Token = createSignedToken("user_es256", ecKid, ecPrivateKey, Jwts.SIG.ES256);
        String rs256Token = createSignedToken("user_rs256", rsaKid, privateKey, Jwts.SIG.RS256);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            // WHEN both tokens are verified THEN each resolves its own key from one JWKS fetch
            assertEquals("user_es256", JwtSessionTokenVerifier.verify(es256Token, options).payload().getSubject());
            assertEquals("user_rs256", JwtSessionTokenVerifier.verify(rs256Token, options).payload().getSubject());
            verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_AlgorithmKeyMismatch_WithLocalPem_ShouldReject() {
        // ES256 token + RSA PEM, and RS256 token + EC PEM: the key decides which algs are acceptable
        String es256Token = createSignedToken("user_123", compositeKid(), ecPrivateKey, Jwts.SIG.ES256);
        String rs256Token = createSignedToken("user_123", "ins_abc", privateKey, Jwts.SIG.RS256);

        TokenVerificationException es256WithRsaKey = assertThrows(TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(es256Token, VerifyTokenOptions.jwtKey(pemPublicKey).build()));
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, es256WithRsaKey.reason());

        TokenVerificationException rs256WithEcKey = assertThrows(TokenVerificationException.class,
            () -> JwtSessionTokenVerifier.verify(rs256Token, VerifyTokenOptions.jwtKey(ecPemPublicKey).build()));
        assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, rs256WithEcKey.reason());
    }

    @Test
    void verify_AlgorithmKeyMismatch_WithRemoteJwks_ShouldReject() throws Exception {
        // GIVEN a JWKS with an RSA key (no alg), an RSA key pinned to RS256 and an EC key
        String rsaKid = "ins_" + UUID.randomUUID();
        String pinnedRsaKid = "ins_" + UUID.randomUUID();
        String ecKid = rsaKid + ":ik_" + UUID.randomUUID();
        stubJwks(new AtomicReference<>(jwks(
            rsaJwk(rsaKid, publicKey, null),
            rsaJwk(pinnedRsaKid, publicKey, "RS256"),
            ecJwk(ecKid, ecPublicKey))));
        VerifyTokenOptions options = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();

        Map<String, String> tokens = Map.of(
            "ES256 header, RSA JWK", createSignedToken("user_123", rsaKid, ecPrivateKey, Jwts.SIG.ES256),
            "RS256 header, EC JWK", createSignedToken("user_123", ecKid, privateKey, Jwts.SIG.RS256),
            "RS512 header, RSA JWK pinned to RS256", createSignedToken("user_123", pinnedRsaKid, privateKey, Jwts.SIG.RS512));

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            for (Map.Entry<String, String> entry : tokens.entrySet()) {
                TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                    () -> JwtSessionTokenVerifier.verify(entry.getValue(), options), entry.getKey());
                assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason(), entry.getKey());
            }
        }
    }

    @Test
    void verify_UnsupportedAlgorithms_ShouldRejectBeforeFetchingJwks() throws Exception {
        String payload = base64Url("{\"sub\":\"user_123\",\"exp\":" + (Instant.now().getEpochSecond() + 3600) + "}");

        // alg=none, with a non-empty signature so the header check (not the part count) rejects it
        String noneToken = base64Url("{\"alg\":\"none\",\"kid\":\"ins_abc\"}") + "." + payload + ".c2ln";

        // HS256 signed with the RSA PEM as the HMAC secret (algorithm confusion)
        String hsInput = base64Url("{\"alg\":\"HS256\",\"kid\":\"ins_abc\"}") + "." + payload;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(pemPublicKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String hs256Token = hsInput + "." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(mac.doFinal(hsInput.getBytes(StandardCharsets.US_ASCII)));

        // ES384 on a P-384 key (only ES256 is accepted for EC keys)
        KeyPairGenerator p384 = KeyPairGenerator.getInstance("EC");
        p384.initialize(new ECGenParameterSpec("secp384r1"));
        KeyPair p384KeyPair = p384.generateKeyPair();
        String es384Token = createSignedToken("user_123", "ins_abc", p384KeyPair.getPrivate(), Jwts.SIG.ES384);

        Map<String, VerifyTokenOptions> localCases = Map.of(
            noneToken, VerifyTokenOptions.jwtKey(pemPublicKey).build(),
            hs256Token, VerifyTokenOptions.jwtKey(pemPublicKey).build(),
            es384Token, VerifyTokenOptions.jwtKey(toPem(p384KeyPair.getPublic())).build());
        for (Map.Entry<String, VerifyTokenOptions> entry : localCases.entrySet()) {
            TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(entry.getKey(), entry.getValue()));
            assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
        }

        // The JWKS path rejects them as well, without a network call
        VerifyTokenOptions remote = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();
        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            for (String token : List.of(noneToken, hs256Token, es384Token)) {
                TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                    () -> JwtSessionTokenVerifier.verify(token, remote));
                assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
            }
            verify(mockHttpClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_UnknownKid_ShouldRefetchJwksOnceThenSucceed() throws Exception {
        // GIVEN a cached JWKS that only holds the RSA key
        String rsaKid = "ins_" + UUID.randomUUID();
        String ecKid = rsaKid + ":ik_" + UUID.randomUUID();
        AtomicReference<String> jwks = new AtomicReference<>(jwks(rsaJwk(rsaKid, publicKey, "RS256")));
        stubJwks(jwks);
        VerifyTokenOptions options = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();
        String rs256Token = createSignedToken("user_rs256", rsaKid, privateKey, Jwts.SIG.RS256);
        String es256Token = createSignedToken("user_es256", ecKid, ecPrivateKey, Jwts.SIG.ES256);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            assertEquals("user_rs256", JwtSessionTokenVerifier.verify(rs256Token, options).payload().getSubject());
            verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

            // WHEN the instance activates its EC key and an ES256 token arrives
            jwks.set(jwks(rsaJwk(rsaKid, publicKey, "RS256"), ecJwk(ecKid, ecPublicKey)));

            // THEN the unknown kid triggers exactly one refetch, and the refreshed set serves both kids
            assertEquals("user_es256", JwtSessionTokenVerifier.verify(es256Token, options).payload().getSubject());
            assertEquals("user_es256", JwtSessionTokenVerifier.verify(es256Token, options).payload().getSubject());
            assertEquals("user_rs256", JwtSessionTokenVerifier.verify(rs256Token, options).payload().getSubject());
            verify(mockHttpClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_UnknownKid_ShouldRefetchOnceThenFailAndDropRemovedKeys() throws Exception {
        // GIVEN a cached JWKS with the RSA key
        String rsaKid = "ins_" + UUID.randomUUID();
        String ecKid = rsaKid + ":ik_" + UUID.randomUUID();
        AtomicReference<String> jwks = new AtomicReference<>(jwks(rsaJwk(rsaKid, publicKey, "RS256")));
        stubJwks(jwks);
        VerifyTokenOptions options = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();
        String rs256Token = createSignedToken("user_rs256", rsaKid, privateKey, Jwts.SIG.RS256);
        String unknownToken = createSignedToken("user_123", "ins_unknown:ik_unknown", ecPrivateKey, Jwts.SIG.ES256);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            assertEquals("user_rs256", JwtSessionTokenVerifier.verify(rs256Token, options).payload().getSubject());

            // WHEN the JWKS no longer holds the RSA key and a token with an unknown kid arrives
            jwks.set(jwks(ecJwk(ecKid, ecPublicKey)));
            TokenVerificationException unknown = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(unknownToken, options));

            // THEN it fails after one refetch, and the error does not list the available kids
            assertEquals(TokenVerificationErrorReason.JWK_KID_MISMATCH, unknown.reason());
            assertTrue(unknown.getMessage() == null || !unknown.getMessage().contains(ecKid));
            verify(mockHttpClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));

            // AND the removed RSA key is no longer trusted, since the refetch replaced the cached set
            TokenVerificationException removed = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(rs256Token, options));
            assertEquals(TokenVerificationErrorReason.JWK_KID_MISMATCH, removed.reason());
            verify(mockHttpClient, times(3)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_Es256_WithOffCurveJwk_ShouldFailToResolve() throws Exception {
        // GIVEN an EC JWK whose point (1, 1) is not on P-256
        String ecKid = compositeKid();
        String offCurve = String.format(
            "{\"kty\":\"EC\",\"kid\":\"%s\",\"alg\":\"ES256\",\"use\":\"sig\",\"crv\":\"P-256\",\"x\":\"%s\",\"y\":\"%s\"}",
            ecKid, base64Url32(BigInteger.ONE), base64Url32(BigInteger.ONE));
        stubJwks(new AtomicReference<>(jwks(offCurve)));
        VerifyTokenOptions options = VerifyTokenOptions.secretKey(uniqueSecretKey()).build();
        String token = createSignedToken("user_123", ecKid, ecPrivateKey, Jwts.SIG.ES256);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);
            TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(token, options));
            assertEquals(TokenVerificationErrorReason.JWK_FAILED_TO_RESOLVE, exception.reason());
        }
    }

    @Test
    void verify_PinnedRsaPemWithEs256Token_ShouldFallBackToJwksWhenSecretKeyPresent() throws Exception {
        // GIVEN an RSA jwtKey (pinned before the instance moved to ES256) plus a secret key
        String ecKid = compositeKid();
        stubJwks(new AtomicReference<>(jwks(ecJwk(ecKid, ecPublicKey))));
        VerifyTokenOptions options = pinnedPemWithSecretKey(pemPublicKey);
        String token = createSignedToken("user_es256", ecKid, ecPrivateKey, Jwts.SIG.ES256);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            // WHEN / THEN the token verifies against the JWKS key with the token's kid
            assertEquals("user_es256", JwtSessionTokenVerifier.verify(token, options).payload().getSubject());
            verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @Test
    void verify_PinnedCompatiblePemWithBadSignature_ShouldNotFallBackToJwks() throws Exception {
        // GIVEN an RSA jwtKey plus a secret key, and an RS256 token signed by a different RSA key
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String token = createSignedToken("user_123", "ins_abc", generator.generateKeyPair().getPrivate(), Jwts.SIG.RS256);
        VerifyTokenOptions options = pinnedPemWithSecretKey(pemPublicKey);

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(mockHttpClient);

            // WHEN / THEN the pinned key's signature failure is final
            TokenVerificationException exception = assertThrows(TokenVerificationException.class,
                () -> JwtSessionTokenVerifier.verify(token, options));
            assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, exception.reason());
            verify(mockHttpClient, never()).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    // ES256 helper methods
    private static String createSignedToken(String subject, String kid, Key signingKey, SignatureAlgorithm alg) {
        return Jwts.builder()
            .header().keyId(kid).and()
            .subject(subject)
            .issuer("https://clerk.test")
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith((PrivateKey) signingKey, alg)
            .compact();
    }

    private void stubJwks(AtomicReference<String> body) throws Exception {
        when(mockHttpResponse.statusCode()).thenReturn(200);
        when(mockHttpResponse.body()).thenAnswer(invocation -> body.get());
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
            .thenReturn(mockHttpResponse);
    }

    private static VerifyTokenOptions pinnedPemWithSecretKey(String pem) {
        return new VerifyTokenOptions(Optional.of(uniqueSecretKey()), Optional.of(pem), Optional.empty(),
            Optional.empty(), Set.of(), Optional.empty(), Optional.empty(), Optional.empty(), false);
    }

    private static String uniqueSecretKey() {
        // the JWKS cache is static and scoped by secret key, so isolate each test's entries
        return "sk_test_" + UUID.randomUUID();
    }

    private static String compositeKid() {
        return "ins_" + UUID.randomUUID() + ":ik_" + UUID.randomUUID();
    }

    private static String jwks(String... keys) {
        return "{\"keys\":[" + String.join(",", keys) + "]}";
    }

    private static String rsaJwk(String kid, RSAPublicKey key, String alg) {
        String n = Base64.getUrlEncoder().withoutPadding().encodeToString(key.getModulus().toByteArray());
        String e = Base64.getUrlEncoder().withoutPadding().encodeToString(key.getPublicExponent().toByteArray());
        String algField = alg == null ? "" : String.format("\"alg\":\"%s\",", alg);
        return String.format("{\"kty\":\"RSA\",\"kid\":\"%s\",%s\"use\":\"sig\",\"n\":\"%s\",\"e\":\"%s\"}",
            kid, algField, n, e);
    }

    private static String ecJwk(String kid, ECPublicKey key) {
        return String.format(
            "{\"kty\":\"EC\",\"kid\":\"%s\",\"alg\":\"ES256\",\"use\":\"sig\",\"crv\":\"P-256\",\"x\":\"%s\",\"y\":\"%s\"}",
            kid, base64Url32(key.getW().getAffineX()), base64Url32(key.getW().getAffineY()));
    }

    private static String base64Url32(BigInteger value) {
        // JWK EC coordinates are fixed-length (32 bytes for P-256), unsigned, big-endian
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[32];
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, fixed, 32 - length, length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(fixed);
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String toPem(PublicKey key) {
        return "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(key.getEncoded())
            + "\n-----END PUBLIC KEY-----";
    }

    // Helper methods
    private String createToken(String subject, String issuer, Date issuedAt, Date expiration, String audience) {
        JwtBuilder builder = Jwts.builder()
            .subject(subject)
            .issuer(issuer)
            .issuedAt(issuedAt)
            .expiration(expiration)
            .signWith(privateKey);

        if (audience != null) {
            builder.audience().add(audience);
        }

        return builder.compact();
    }

    private String createTokenWithCustomClaims(Map<String, Object> customClaims) {
        JwtBuilder builder = Jwts.builder()
            .subject("user_123")
            .issuer("https://clerk.test")
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(privateKey);

        customClaims.forEach(builder::claim);

        return builder.compact();
    }

    private String createTokenWithKid(String subject, String kid) {
        return Jwts.builder()
            .header().keyId(kid).and()
            .subject(subject)
            .issuer("https://clerk.test")
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(privateKey)
            .compact();
    }

    private String createTokenWithDifferentKey(Key differentPrivateKey) {
        return Jwts.builder()
            .subject("user_123")
            .issuer("https://clerk.test")
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(differentPrivateKey)
            .compact();
    }

    private String createJwksResponse(String kid, RSAPublicKey publicKey) {
        String n = Base64.getUrlEncoder().withoutPadding().encodeToString(publicKey.getModulus().toByteArray());
        String e = Base64.getUrlEncoder().withoutPadding().encodeToString(publicKey.getPublicExponent().toByteArray());

        return String.format("{\n" +
            "  \"keys\": [\n" +
            "    {\n" +
            "      \"kty\": \"RSA\",\n" +
            "      \"use\": \"sig\",\n" +
            "      \"kid\": \"%s\",\n" +
            "      \"n\": \"%s\",\n" +
            "      \"e\": \"%s\"\n" +
            "    }\n" +
            "  ]\n" +
            "}", kid, n, e);
    }
}
