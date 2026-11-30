package com.clerk.backend_api.helpers.security;

import com.clerk.backend_api.helpers.security.models.APIKeyMachineAuthObject;
import com.clerk.backend_api.helpers.security.models.AuthErrorReason;
import com.clerk.backend_api.helpers.security.models.AuthObject;
import com.clerk.backend_api.helpers.security.models.AuthenticateRequestOptions;
import com.clerk.backend_api.helpers.security.models.M2MMachineAuthObject;
import com.clerk.backend_api.helpers.security.models.MachineAuthVerificationData;
import com.clerk.backend_api.helpers.security.models.OAuthMachineAuthObject;
import com.clerk.backend_api.helpers.security.models.RequestState;
import com.clerk.backend_api.helpers.security.models.SessionAuthObjectV1;
import com.clerk.backend_api.helpers.security.models.SessionAuthObjectV2;
import com.clerk.backend_api.helpers.security.models.TokenVerificationResponse;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureAlgorithm;
import com.clerk.backend_api.helpers.security.models.TokenVerificationErrorReason;
import java.io.IOException;
import java.math.BigInteger;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import java.util.UUID;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class AuthenticateRequestTest {

    @Mock
    private AuthenticateRequestOptions options;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(options.jwtKey()).thenReturn(Optional.empty());
        when(options.secretKey()).thenReturn(Optional.empty());
        when(options.audience()).thenReturn(Optional.of("test"));
        when(options.authorizedParties()).thenReturn(Collections.emptySet());
        when(options.clockSkewInMs()).thenReturn(0L);
    }

    @Test
    public void testMissingToken() {
        Map<String, List<String>> headers = new HashMap<>();
        RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
        assertFalse(result.isSignedIn());
        assertEquals(AuthErrorReason.SESSION_TOKEN_MISSING, result.reason().get());
    }

    @Test
    public void testValidBearerToken() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("session_token"));
        headers.put("authorization", Collections.singletonList("Bearer test-token"));

        TokenVerificationResponse<?> mockResponse = mock(TokenVerificationResponse.class);

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("test-token"), any())).thenReturn(mockResponse);

            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);

            assertTrue(result.isSignedIn());
            assertEquals("test-token", result.token().get());
        }
    }

    @Test
    public void testValidSessionCookie() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("session_token"));
        headers.put("cookie", Collections.singletonList("__session=session-token"));

        TokenVerificationResponse<?> mockResponse = mock(TokenVerificationResponse.class);

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("session-token"), any())).thenReturn(mockResponse);

            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);

            assertTrue(result.isSignedIn());
            assertEquals("session-token", result.token().get());
        }
    }

    @Test
    public void testValidSessionCookieWithAnyAcceptedTokenType() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("any"));
        headers.put("cookie", Collections.singletonList("__session=session-token"));

        TokenVerificationResponse<?> mockResponse = mock(TokenVerificationResponse.class);

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("session-token"), any())).thenReturn(mockResponse);

            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);

            assertTrue(result.isSignedIn());
            assertEquals("session-token", result.token().get());
        }
    }

    @Test
    public void testUnsupportedTokenType() {
        when(options.acceptsToken()).thenReturn(List.of("machine_token", "api_key"));
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("authorization", Collections.singletonList("Bearer unsupported-token"));
        RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
        assertTrue(result.isSignedOut());
        assertEquals(AuthErrorReason.TOKEN_TYPE_NOT_SUPPORTED, result.reason().get());
    }

    @Test
    public void testIOException(){
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("session_token"));
        headers.put("authorization", Collections.singletonList("Bearer fail-token"));

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("fail-token"), any())).thenThrow(new IOException());

            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);

            assertFalse(result.isSignedIn());
            assertEquals(AuthErrorReason.INTERNAL_ERROR, result.reason().get());
        }
    }

    @Test
    public void testAPIKeyMachineAuthObjectConversion() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("api_key"));
        headers.put("authorization", Collections.singletonList("Bearer ak_api-key-token"));
        TokenVerificationResponse<MachineAuthVerificationData> mockResponse = mock(TokenVerificationResponse.class);
        when(mockResponse.payload()).thenReturn(new MachineAuthVerificationData(
            "machine_auth",
            "12345",
            "client-abc",
            "api_key",
            "Test Name",
            "subject-xyz",
            List.of("read", "write"),
            Map.of("role", "admin"),
            1710000000L,
            1710003600L,
            1710007200L,
            false,
            null,
            false,
            "creator-001"
        ));
        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("ak_api-key-token"), any()))
                .thenReturn(mockResponse);
            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
            assertTrue(result.isSignedIn());
            AuthObject authObject = result.toAuth();
            assertNotNull(authObject);
            assertTrue(authObject instanceof APIKeyMachineAuthObject);
            APIKeyMachineAuthObject apiKeyMachineAuthObject = (APIKeyMachineAuthObject) authObject;
            assertEquals("12345", apiKeyMachineAuthObject.getId());
            assertEquals("Test Name", apiKeyMachineAuthObject.getName());
            assertEquals("subject-xyz", apiKeyMachineAuthObject.getUserId());

        }
    }

    @Test
    public void testM2MMachineAuthObjectConversion() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("machine_token"));
        headers.put("authorization", Collections.singletonList("Bearer mt_machine-token"));
        TokenVerificationResponse<MachineAuthVerificationData> mockResponse = mock(TokenVerificationResponse.class);
        when(mockResponse.payload()).thenReturn(new MachineAuthVerificationData(
            "machine_auth",
            "67890",
            "client-def",
            "machine_token",
            "Test Machine",
            "subject-abc",
            List.of("read", "write"),
            Map.of("role", "user"),
            1710000000L,
            1710003600L,
            1710007200L,
            false,
            null,
            false,
            "creator-002"
        ));

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("mt_machine-token"), any()))
                .thenReturn(mockResponse);
            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
            assertTrue(result.isSignedIn());
            AuthObject authObject = result.toAuth();
            assertNotNull(authObject);
            assertTrue(authObject instanceof M2MMachineAuthObject);
            M2MMachineAuthObject m2mMachineAuthObject = (M2MMachineAuthObject) authObject;
            assertEquals("67890", m2mMachineAuthObject.getId());
            assertEquals("Test Machine", m2mMachineAuthObject.getName());
            assertEquals("subject-abc", m2mMachineAuthObject.getMachineId());
        }
    }

    @Test
    public void testOAuthMachineAuthObjectConversion() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("oauth_token"));
        headers.put("authorization", Collections.singletonList("Bearer oat_oauth-token"));
        TokenVerificationResponse<MachineAuthVerificationData> mockResponse = mock(TokenVerificationResponse.class);
        when(mockResponse.payload()).thenReturn(new MachineAuthVerificationData(
            "machine_auth",
            "11223",
            "client-xyz",
            "oauth_token",
            "OAuth Client",
            "subject-oauth",
            List.of("read", "write"),
            Map.of("role", "oauth_user"),
            1710000000L,
            1710003600L,
            1710007200L,
            false,
            null,
            false,
            "creator-003"
        ));

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("oat_oauth-token"), any()))
                .thenReturn(mockResponse);
            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
            assertTrue(result.isSignedIn());
            AuthObject authObject = result.toAuth();
            assertNotNull(authObject);
            assertTrue(authObject instanceof OAuthMachineAuthObject);
            OAuthMachineAuthObject oauthMachineAuthObject = (OAuthMachineAuthObject) authObject;
            assertEquals("11223", oauthMachineAuthObject.getId());
            assertEquals("OAuth Client", oauthMachineAuthObject.getName());
            assertEquals("subject-oauth", oauthMachineAuthObject.getUserId());
        }
    }

    @Test
    public void testSessionTokenV1Conversion() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("session_token"));
        headers.put("authorization", Collections.singletonList("Bearer session-token-v1"));

        TokenVerificationResponse<Map<String, Object>> mockResponse = mock(TokenVerificationResponse.class);
        when(mockResponse.payload()).thenReturn(Map.of(
            "sid", "session-id",
            "sub", "subject-id",
            "org_id", "org-id",
            "org_role", "admin",
            "org_permissions", List.of("read", "write"),
            "fva", List.of(1, 2),
            "v", 1
        ));

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("session-token-v1"), any()))
                .thenReturn(mockResponse);
            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
            assertTrue(result.isSignedIn());
            AuthObject authObject = result.toAuth();
            assertNotNull(authObject);
            assertTrue(authObject instanceof SessionAuthObjectV1);
            SessionAuthObjectV1 sessionAuthObject = (SessionAuthObjectV1) authObject;
            assertEquals("session-id", sessionAuthObject.getSessionId());
            assertEquals("subject-id", sessionAuthObject.getUserId());
        }
    }

    @Test
    public void testSessionTokenV2Conversion() {
        Map<String, List<String>> headers = new HashMap<>();
        when(options.acceptsToken()).thenReturn(List.of("session_token"));
        headers.put("authorization", Collections.singletonList("Bearer session-token-v2"));

        TokenVerificationResponse<Map<String, Object>> mockResponse = mock(TokenVerificationResponse.class);
        when(mockResponse.payload()).thenReturn(Map.of(
            "sid", "session-id-v2",
            "sub", "subject-id-v2",
            "iss", "issuer-id",
            "exp", 1710000000L,
            "iat", 1709996400L,
            "jti", "jti-id",
            "role", "user",
            "fva", List.of(1, 2),
            "v", 2
        ));

        try (MockedStatic<VerifyToken> mocked = mockStatic(VerifyToken.class)) {
            mocked.when(() -> VerifyToken.verifyToken(eq("session-token-v2"), any()))
                .thenReturn(mockResponse);
            RequestState result = AuthenticateRequest.authenticateRequest(headers, options);
            assertTrue(result.isSignedIn());
            AuthObject authObject = result.toAuth();
            assertNotNull(authObject);
            assertTrue(authObject instanceof SessionAuthObjectV2);
            SessionAuthObjectV2 sessionAuthObject = (SessionAuthObjectV2) authObject;
            assertEquals("session-id-v2", sessionAuthObject.getSid());
            assertEquals("subject-id-v2", sessionAuthObject.getSub());
        }
    }


    // jwtKey + secretKey: a jwtKey that cannot verify the token's algorithm falls back to JWKS.
    // This is what keeps CLERK_JWT_KEY + CLERK_SECRET_KEY setups signed in when an instance
    // moves between RS256 and ES256.

    @Test
    public void testJwtKeyWithSecretKey_AlgorithmMismatchFallsBackToJwks() throws Exception {
        KeyPair rsa = rsaKeyPair();
        KeyPair ec = ecKeyPair();
        String rsaKid = "ins_" + UUID.randomUUID();
        String ecKid = rsaKid + ":ik_" + UUID.randomUUID();
        String jwks = "{\"keys\":[" + rsaJwk(rsaKid, (RSAPublicKey) rsa.getPublic()) + ","
            + ecJwk(ecKid, (ECPublicKey) ec.getPublic()) + "]}";

        // name, pinned PEM, token
        Object[][] cases = {
            // RSA pin (set before ES256 activation) + ES256 token
            {"RSA PEM, ES256 token", toPem(rsa.getPublic()), sessionToken(ecKid, ec.getPrivate(), Jwts.SIG.ES256)},
            // EC pin (set after activation) + RS256 token minted before activation
            {"EC PEM, RS256 token", toPem(ec.getPublic()), sessionToken(rsaKid, rsa.getPrivate(), Jwts.SIG.RS256)},
        };

        for (Object[] testCase : cases) {
            HttpClient httpClient = jwksHttpClient(jwks);
            AuthenticateRequestOptions options = AuthenticateRequestOptions
                .jwtKey((String) testCase[1])
                .secretKey("sk_test_" + UUID.randomUUID())
                .build();

            try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
                mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(httpClient);

                RequestState result = AuthenticateRequest.authenticateRequest(bearer((String) testCase[2]), options);

                assertTrue(result.isSignedIn(), (String) testCase[0]);
                verify(httpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
            }
        }
    }

    @Test
    public void testJwtKeyWithSecretKey_CompatibleKeyBadSignatureSignsOutWithoutFetching() throws Exception {
        // GIVEN an RSA pin and an RS256 token signed by a different RSA key
        KeyPair pinned = rsaKeyPair();
        String token = sessionToken("ins_" + UUID.randomUUID(), rsaKeyPair().getPrivate(), Jwts.SIG.RS256);
        HttpClient httpClient = jwksHttpClient("{\"keys\":[]}");
        AuthenticateRequestOptions options = AuthenticateRequestOptions
            .jwtKey(toPem(pinned.getPublic()))
            .secretKey("sk_test_" + UUID.randomUUID())
            .build();

        try (MockedStatic<HttpClient> mockedHttpClient = mockStatic(HttpClient.class)) {
            mockedHttpClient.when(HttpClient::newHttpClient).thenReturn(httpClient);

            RequestState result = AuthenticateRequest.authenticateRequest(bearer(token), options);

            // THEN the pinned key's verdict is final: signed out, no JWKS fetch
            assertTrue(result.isSignedOut());
            assertEquals(TokenVerificationErrorReason.TOKEN_INVALID, result.reason().get());
            verify(httpClient, times(0)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        }
    }

    @SuppressWarnings("unchecked")
    private static HttpClient jwksHttpClient(String jwks) throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(jwks);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        return httpClient;
    }

    private static Map<String, List<String>> bearer(String token) {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("authorization", Collections.singletonList("Bearer " + token));
        return headers;
    }

    private static String sessionToken(String kid, PrivateKey key, SignatureAlgorithm alg) {
        return Jwts.builder()
            .header().keyId(kid).and()
            .subject("user_123")
            .issuedAt(new Date())
            .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
            .signWith(key, alg)
            .compact();
    }

    private static KeyPair rsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static KeyPair ecKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static String toPem(PublicKey key) {
        return "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(key.getEncoded())
            + "\n-----END PUBLIC KEY-----";
    }

    private static String rsaJwk(String kid, RSAPublicKey key) {
        return String.format("{\"kty\":\"RSA\",\"kid\":\"%s\",\"alg\":\"RS256\",\"use\":\"sig\",\"n\":\"%s\",\"e\":\"%s\"}",
            kid, base64Url(key.getModulus()), base64Url(key.getPublicExponent()));
    }

    private static String ecJwk(String kid, ECPublicKey key) {
        return String.format(
            "{\"kty\":\"EC\",\"kid\":\"%s\",\"alg\":\"ES256\",\"use\":\"sig\",\"crv\":\"P-256\",\"x\":\"%s\",\"y\":\"%s\"}",
            kid, base64Url32(key.getW().getAffineX()), base64Url32(key.getW().getAffineY()));
    }

    private static String base64Url(BigInteger value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray());
    }

    private static String base64Url32(BigInteger value) {
        // fixed-length, unsigned, big-endian P-256 coordinate
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[32];
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, fixed, 32 - length, length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(fixed);
    }
}
