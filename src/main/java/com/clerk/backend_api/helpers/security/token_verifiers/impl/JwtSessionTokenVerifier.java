package com.clerk.backend_api.helpers.security.token_verifiers.impl;

import com.clerk.backend_api.helpers.security.Cache;
import com.clerk.backend_api.helpers.security.models.TokenVerificationErrorReason;
import com.clerk.backend_api.helpers.security.models.TokenVerificationException;
import com.clerk.backend_api.helpers.security.models.TokenVerificationResponse;
import com.clerk.backend_api.helpers.security.models.VerifyTokenOptions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.PrematureJwtException;
import io.jsonwebtoken.impl.DefaultClaims;
import io.jsonwebtoken.impl.security.ConstantKeyLocator;
import io.jsonwebtoken.security.SecureDigestAlgorithm;
import io.jsonwebtoken.security.SignatureAlgorithm;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public class JwtSessionTokenVerifier {

    /**
     * JWKS cache. Each entry holds the full {@code keys} array of one JWKS, scoped by
     * the configuration used to fetch it (see {@link #jwksCacheKey}).
     */
    private static final Cache jwksCache = new Cache();

    private static final Logger LOGGER = Logger.getLogger(JwtSessionTokenVerifier.class.getName());
    private static final AtomicBoolean PEM_FALLBACK_WARNED = new AtomicBoolean(false);

    private static final String ES256 = "ES256";
    private static final Set<String> RSA_ALGORITHMS = Set.of("RS256", "RS384", "RS512");
    private static final int P256_COORDINATE_LENGTH = 32;

    /**
     * Verifies a Clerk-generated token signature. Networkless if the options.jwtKey
     * is provided.
     * Otherwise, permforms a network call to retrieve the JWKS from Clerk's Backend
     * API.
     *
     * @param token   The token to verify.
     * @param options The options associated with parsing and verifying the JWT.
     * @return Claims (being a map of properties with specialized accessors for
     * standard claim properties).
     * @throws TokenVerificationException if token does not verify. A
     *                                    causing exception if present should not be considered part of
     *                                    the public API (subject to change).
     */
    public static TokenVerificationResponse<Claims> verify(String token, VerifyTokenOptions options) throws TokenVerificationException {

        PublicKey key;
        String alg;
        if (options.jwtKey().isPresent()) {
            PublicKey localKey = getLocalJwtKey(options.jwtKey().get());
            if (token == null || token.isEmpty()) {
                // keep the networkless path's existing behaviour (previously thrown by the JJWT parser)
                throw new IllegalArgumentException("JWT String cannot be null or empty.");
            }
            JsonNode header = parseHeader(token);
            alg = parseAlg(header);
            if (isKeyCompatibleWithAlgorithm(localKey, alg)) {
                // A compatible pinned key is authoritative: a signature failure never falls back to JWKS.
                key = localKey;
            } else if (options.secretKey().isPresent()) {
                // The pinned key cannot verify this algorithm (e.g. an RSA PEM and an ES256 token),
                // so resolve the signing key from JWKS by kid instead.
                if (PEM_FALLBACK_WARNED.compareAndSet(false, true)) {
                    LOGGER.warning("Clerk: the configured jwtKey cannot verify " + alg
                            + " session tokens; falling back to JWKS. Update jwtKey to the current"
                            + " JWT public key from the Clerk Dashboard.");
                }
                key = getRemoteJwtKey(parseKid(header), alg, options);
            } else {
                throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
            }
        } else if (options.secretKey().isPresent()) {
            JsonNode header = parseHeader(token);
            alg = parseAlg(header);
            key = getRemoteJwtKey(parseKid(header), alg, options);
        } else {
            throw new TokenVerificationException(TokenVerificationErrorReason.SECRET_KEY_MISSING);
        }

        JwtParserBuilder builder = Jwts //
                .parser() //
                .clockSkewSeconds(options.clockSkewInMs() / 1000) //
                .keyLocator(new ConstantKeyLocator(key, null));

        // Only accept the algorithm already checked against the key above.
        SignatureAlgorithm expected = signatureAlgorithm(alg);
        for (SecureDigestAlgorithm<?, ?> supported : Jwts.SIG.get().values()) {
            if (!supported.getId().equals(expected.getId())) {
                builder.sig().remove(supported);
            }
        }

        options.audience().ifPresent(builder::requireAudience);

        JwtParser parser = builder.build();

        Claims payload;

        try {
            // note that exp (expiration) and nbf (not before) are enforced by the parser
            // so we don't have to make additional checks for them
            // ExpiredJwtException, PrematureJwtException are thrown

            // the presence of a subject field is also enforced by the parser
            // JwtException is thrown

            payload = parser.parseSignedClaims(token).getPayload();
        } catch (ExpiredJwtException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_EXPIRED, e);
        } catch (PrematureJwtException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_NOT_ACTIVE_YET, e);
        } catch (JwtException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID, e);
        }

        String azp = (String) payload.get("azp");
        if (azp != null && !options.authorizedParties().isEmpty()) {
            if (!options.authorizedParties().contains(azp)) {
                throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID_AUTHORIZED_PARTIES);
            }
        }

        Date iat = payload.getIssuedAt();
        Date now = new Date();
        if (iat != null && iat.getTime() > now.getTime() + options.clockSkewInMs()) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_IAT_IN_THE_FUTURE);
        }

        Claims claims = payload;
        Map<String, Object> updatedClaimsMap = new HashMap<>(claims);

        if ("2".equals(String.valueOf(claims.get("v")))) {
            Object orgObject = claims.get("o");
            if (orgObject instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> orgClaims = (Map<String, Object>) orgObject;

                updatedClaimsMap.put("org_id", orgClaims.get("id"));
                updatedClaimsMap.put("org_slug", orgClaims.get("slg"));
                updatedClaimsMap.put("org_role", orgClaims.get("rol"));

                List<String> orgPermissions = computeOrgPermissions(claims);
                if (!orgPermissions.isEmpty()) {
                    updatedClaimsMap.put("org_permissions", orgPermissions);
                }
            }
        }

        Claims updatedClaims = new DefaultClaims(updatedClaimsMap);

        return new TokenVerificationResponse<>(updatedClaims);
    }

    @SuppressWarnings("unchecked")
    private static List<String> computeOrgPermissions(Claims claims) {
        String featuresStr = (String) claims.get("fea");
        if (featuresStr == null) {
            return new ArrayList<>();
        }
        String permissionsStr = (String) ((Map<String, Object>) claims.get("o")).get("per");
        String mappingsStr = (String) ((Map<String, Object>) claims.get("o")).get("fpm");

        String[] features = featuresStr.split(",");
        String[] permissions = permissionsStr.split(",");
        String[] mappings = mappingsStr.split(",");

        List<String> orgPermissions = new ArrayList<>();

        for (int idx = 0; idx < mappings.length; idx++) {
            String mapping = mappings[idx];
            String[] featureParts = features[idx].split(":");
            if (featureParts.length != 2) continue;

            String scope = featureParts[0];
            String feature = featureParts[1];

            if (!scope.contains("o")) continue;

            String binary = Integer.toBinaryString(Integer.parseInt(mapping)).replaceAll("^0+", "");
            String reversedBinary = new StringBuilder(binary).reverse().toString();

            for (int i = 0; i < reversedBinary.length(); i++) {
                if (reversedBinary.charAt(i) == '1' && i < permissions.length) {
                    orgPermissions.add("org:" + feature + ":" + permissions[i]);
                }
            }
        }

        return orgPermissions;
    }

    /**
     * Converts a PEM formatted SPKI public key (RSA or EC P-256) to a PublicKey
     * that can be used for networkless verification.
     *
     * @param jwtKey The PEM formatted public key.
     * @return The RSA or EC public key.
     * @throws TokenVerificationException if the public key could not be resolved.
     */
    private static PublicKey getLocalJwtKey(String jwtKey) throws TokenVerificationException {

        String pemContent = jwtKey.replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");

        byte[] decodedKey;
        try {
            decodedKey = Base64.getDecoder().decode(pemContent);
        } catch (IllegalArgumentException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.JWK_LOCAL_INVALID, e);
        }

        Exception lastError = null;
        for (String keyAlgorithm : new String[] {"RSA", "EC"}) {
            try {
                return KeyFactory.getInstance(keyAlgorithm).generatePublic(new X509EncodedKeySpec(decodedKey));
            } catch (Exception e) {
                lastError = e;
            }
        }
        throw new TokenVerificationException(TokenVerificationErrorReason.JWK_LOCAL_INVALID, lastError);
    }

    /**
     * Retrieves the public key used to sign the token from Clerk's Backend API.
     * <p>
     * The key is looked up by kid in the cached JWKS for this configuration. If the
     * kid is not there (or nothing is cached), the JWKS is fetched once, bypassing the
     * cache, and the cached set is replaced with the fetched one.
     *
     * @param kid     The key identifier from the token header.
     * @param alg     The algorithm from the token header.
     * @param options The options used for token verification.
     * @return The public key, checked to be compatible with {@code alg}.
     * @throws TokenVerificationException if the public key could not be resolved.
     */
    private static PublicKey getRemoteJwtKey(String kid, String alg, VerifyTokenOptions options)
            throws TokenVerificationException {

        JsonNode jwk;
        if (options.skipJwksCache()) {
            // Bypass cache reads and writes, fetch directly from API
            jwk = findJwk(fetchJwks(options), kid);
        } else {
            String cacheKey = jwksCacheKey(options);
            jwk = findJwk(readCachedJwks(cacheKey), kid);
            if (jwk == null) {
                // Unknown kid (or cold cache): refetch once and replace the cached set,
                // so keys removed from the JWKS stop being trusted.
                JsonNode keys = fetchJwks(options);
                jwksCache.set(cacheKey, keys.toString());
                jwk = findJwk(keys, kid);
            }
        }

        if (jwk == null) {
            throw new TokenVerificationException(TokenVerificationErrorReason.JWK_KID_MISMATCH);
        }

        PublicKey key = jwkToPublicKey(jwk);
        if (!isKeyCompatibleWithAlgorithm(key, alg) || !jwkAllowsAlgorithm(jwk, alg)) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
        }
        return key;
    }

    /** A JWK that declares an {@code alg} only verifies tokens signed with that algorithm. */
    private static boolean jwkAllowsAlgorithm(JsonNode jwk, String alg) {
        JsonNode jwkAlg = jwk.get("alg");
        return jwkAlg == null || jwkAlg.isNull() || alg.equals(jwkAlg.asText());
    }

    private static JsonNode readCachedJwks(String cacheKey) {
        String cached = jwksCache.get(cacheKey);
        if (cached == null) {
            return null;
        }
        try {
            return new ObjectMapper().readTree(cached);
        } catch (IOException e) {
            return null;
        }
    }

    private static JsonNode findJwk(JsonNode keys, String kid) {
        if (keys == null || !keys.isArray()) {
            return null;
        }
        for (JsonNode node : keys) {
            JsonNode nodeKid = node.get("kid");
            if (nodeKid != null && nodeKid.isTextual() && kid.equals(nodeKid.asText())) {
                return node;
            }
        }
        return null;
    }

    private static String jwksCacheKey(VerifyTokenOptions options) {
        try {
            byte[] scope = new ObjectMapper().writeValueAsBytes(List.of(
                options.apiUrl(), options.apiVersion(), options.secretKey().orElseThrow()));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(scope);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unable to create JWKS cache key", e);
        }
    }

    /**
     * Converts a JWK (RSA, or EC on P-256) to a PublicKey.
     *
     * @param jwk The JWK JSON node.
     * @return The public key.
     * @throws TokenVerificationException if the JWK is malformed or of an unsupported type.
     */
    private static PublicKey jwkToPublicKey(JsonNode jwk) throws TokenVerificationException {
        try {
            String kty = jwk.path("kty").asText();
            if ("RSA".equals(kty)) {
                BigInteger n = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.get("n").asText()));
                BigInteger e = new BigInteger(1, Base64.getUrlDecoder().decode(jwk.get("e").asText()));
                return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
            }
            if ("EC".equals(kty) && "P-256".equals(jwk.path("crv").asText())) {
                byte[] x = Base64.getUrlDecoder().decode(jwk.get("x").asText());
                byte[] y = Base64.getUrlDecoder().decode(jwk.get("y").asText());
                if (x.length != P256_COORDINATE_LENGTH || y.length != P256_COORDINATE_LENGTH) {
                    throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_RESOLVE);
                }
                ECParameterSpec p256 = P256.SPEC;
                ECPoint point = new ECPoint(new BigInteger(1, x), new BigInteger(1, y));
                if (!isOnCurve(point, p256)) {
                    throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_RESOLVE);
                }
                return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, p256));
            }
        } catch (TokenVerificationException e) {
            throw e;
        } catch (Exception e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_RESOLVE, e);
        }
        throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_RESOLVE);
    }

    /**
     * Whether {@code key} can verify a token signed with {@code alg}. RS256/RS384/RS512
     * need an RSA key; ES256 needs an EC key on P-256. An RSA key never verifies ES256
     * and an EC key never verifies RS*.
     */
    private static boolean isKeyCompatibleWithAlgorithm(PublicKey key, String alg) {
        if (RSA_ALGORITHMS.contains(alg)) {
            return key instanceof RSAPublicKey;
        }
        if (ES256.equals(alg)) {
            return key instanceof ECPublicKey && isP256(((ECPublicKey) key).getParams());
        }
        return false;
    }

    private static SignatureAlgorithm signatureAlgorithm(String alg) {
        switch (alg) {
            case "RS256":
                return Jwts.SIG.RS256;
            case "RS384":
                return Jwts.SIG.RS384;
            case "RS512":
                return Jwts.SIG.RS512;
            case ES256:
                return Jwts.SIG.ES256;
            default:
                throw new IllegalArgumentException("Unsupported algorithm");
        }
    }

    private static boolean isP256(ECParameterSpec params) {
        ECParameterSpec p256 = P256.SPEC;
        return params != null
                && p256.getCurve().equals(params.getCurve())
                && p256.getGenerator().equals(params.getGenerator())
                && p256.getOrder().equals(params.getOrder())
                && p256.getCofactor() == params.getCofactor();
    }

    private static boolean isOnCurve(ECPoint point, ECParameterSpec params) {
        BigInteger p = ((ECFieldFp) params.getCurve().getField()).getP();
        BigInteger x = point.getAffineX();
        BigInteger y = point.getAffineY();
        if (x.signum() < 0 || x.compareTo(p) >= 0 || y.signum() < 0 || y.compareTo(p) >= 0) {
            return false;
        }
        BigInteger lhs = y.modPow(BigInteger.TWO, p);
        BigInteger rhs = x.pow(3)
                .add(params.getCurve().getA().multiply(x))
                .add(params.getCurve().getB())
                .mod(p);
        return lhs.equals(rhs);
    }

    /** Lazily resolved P-256 (secp256r1) domain parameters. */
    private static final class P256 {
        static final ECParameterSpec SPEC = load();

        private static ECParameterSpec load() {
            try {
                AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
                params.init(new ECGenParameterSpec("secp256r1"));
                return params.getParameterSpec(ECParameterSpec.class);
            } catch (Exception e) {
                throw new IllegalStateException("P-256 curve is not available", e);
            }
        }
    }

    /**
     * Parses the token header without verifying the signature.
     *
     * @param token The token to parse.
     * @return The header JSON object.
     * @throws TokenVerificationException if the header cannot be parsed.
     */
    private static JsonNode parseHeader(String token) throws TokenVerificationException {

        // https://github.com/jwtk/jjwt/discussions/923
        // parseClaimsJwt() is deprecated since version 0.12.0 and
        // parseUnsecuredClaims()
        // does not allow to parse the token header without verifying the JWS signature.
        // Since we are only interested in the kid and alg, the header is parsed manually.

        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
        }

        try {
            JsonNode header = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(parts[0]));
            if (header == null || !header.isObject()) {
                throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
            }
            return header;
        } catch (IOException | IllegalArgumentException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID, e);
        }
    }

    /**
     * Returns the token's alg, rejecting anything other than RS256, RS384, RS512 and ES256
     * (including "none" and HMAC algorithms).
     */
    private static String parseAlg(JsonNode header) throws TokenVerificationException {
        JsonNode alg = header.get("alg");
        if (alg == null || !alg.isTextual()
                || !(RSA_ALGORITHMS.contains(alg.asText()) || ES256.equals(alg.asText()))) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
        }
        return alg.asText();
    }

    /**
     * Returns the key identifier (kid) from the token header. The kid is opaque: both
     * {@code ins_<id>} and composite {@code ins_<id>:<key id>} values are used as-is.
     */
    private static String parseKid(JsonNode header) throws TokenVerificationException {
        JsonNode kid = header.get("kid");
        if (kid == null || !kid.isTextual()) {
            throw new TokenVerificationException(TokenVerificationErrorReason.TOKEN_INVALID);
        }
        return kid.asText();
    }

    /**
     * Fetches the JSON Web Key Set (JWKS) from Clerk's Backend API.
     *
     * @param options The options used for token verification.
     * @return The JWKS keys array as a JSON node.
     * @throws TokenVerificationException if the JWKS cannot be fetched.
     */
    private static JsonNode fetchJwks(VerifyTokenOptions options) throws TokenVerificationException {

        if (options.secretKey().isEmpty()) {
            throw new TokenVerificationException(TokenVerificationErrorReason.SECRET_KEY_MISSING);
        }

        String jwksUrl = String.format("%s/%s/jwks", options.apiUrl(), options.apiVersion());
        String bearerAuth = String.format("Bearer %s", options.secretKey().get());

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(jwksUrl))
                .header("Accept", "application/json")
                .header("Authorization", bearerAuth)
                .build();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_LOAD);
            }

            ObjectMapper mapper = new ObjectMapper();
            JsonNode keysNode = mapper.readTree(response.body()).get("keys");

            if (keysNode.isArray()) {
                return keysNode;
            }
            throw new TokenVerificationException(TokenVerificationErrorReason.JWK_REMOTE_INVALID);

        } catch (IOException | InterruptedException e) {
            throw new TokenVerificationException(TokenVerificationErrorReason.JWK_FAILED_TO_LOAD, e);
        }
    }
}
