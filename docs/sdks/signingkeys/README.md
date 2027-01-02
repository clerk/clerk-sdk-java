# SigningKeys

## Overview

### Available Operations

* [list](#list) - List signing keys
* [promote](#promote) - Promote a signing key
* [rollback](#rollback) - Roll back to a signing key
* [revoke](#revoke) - Revoke a signing key

## list

Returns a paginated list of the instance's active (`signing` and `verify_only`) signing keys, ordered newest first.
Revoked keys are excluded. Private key material is never returned.

### Example Usage

<!-- UsageSnippet language="java" operationID="ListSigningKeys" method="get" path="/signing_keys" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.ListSigningKeysResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        ListSigningKeysResponse res = sdk.signingKeys().list()
                .limit(10L)
                .offset(0L)
                .call();

        if (res.signingKeys().isPresent()) {
            System.out.println(res.signingKeys().get());
        }
    }
}
```

### Parameters

| Parameter                                                                                                                                 | Type                                                                                                                                      | Required                                                                                                                                  | Description                                                                                                                               |
| ----------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| `limit`                                                                                                                                   | *Optional\<Long>*                                                                                                                         | :heavy_minus_sign:                                                                                                                        | Applies a limit to the number of results returned.<br/>Can be used for paginating the results together with `offset`.                     |
| `offset`                                                                                                                                  | *Optional\<Long>*                                                                                                                         | :heavy_minus_sign:                                                                                                                        | Skip the first `offset` results when paginating.<br/>Needs to be an integer greater or equal to zero.<br/>To be used in conjunction with `limit`. |

### Response

**[ListSigningKeysResponse](../../models/operations/ListSigningKeysResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 401, 403, 422        | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## promote

Promotes a `verify_only` signing key to `signing` so that it signs new tokens, demoting the previously active signing key to `verify_only`.
The demoted key continues to verify existing tokens until it is revoked.

Only promote a new key after all of your token verifiers and JWKS caches have fetched it; otherwise tokens signed by the promoted key may be rejected until caches refresh. The API does not enforce a wait because only you know when your verifiers have the new key.

### Example Usage

<!-- UsageSnippet language="java" operationID="PromoteSigningKey" method="post" path="/signing_keys/{signing_key_id}/promote" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.PromoteSigningKeyResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        PromoteSigningKeyResponse res = sdk.signingKeys().promote()
                .signingKeyId("<id>")
                .call();

        if (res.signingKey().isPresent()) {
            System.out.println(res.signingKey().get());
        }
    }
}
```

### Parameters

| Parameter                             | Type                                  | Required                              | Description                           |
| ------------------------------------- | ------------------------------------- | ------------------------------------- | ------------------------------------- |
| `signingKeyId`                        | *String*                              | :heavy_check_mark:                    | The ID of the signing key to promote. |

### Response

**[PromoteSigningKeyResponse](../../models/operations/PromoteSigningKeyResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 401, 403, 404, 409, 422   | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## rollback

Promotes a `verify_only` signing key back to `signing` as a rollback of a previous promotion, demoting the currently active signing key to `verify_only` without scheduling automatic revocation of the demoted key.

### Example Usage

<!-- UsageSnippet language="java" operationID="RollbackSigningKey" method="post" path="/signing_keys/{signing_key_id}/rollback" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.RollbackSigningKeyResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        RollbackSigningKeyResponse res = sdk.signingKeys().rollback()
                .signingKeyId("<id>")
                .call();

        if (res.signingKey().isPresent()) {
            System.out.println(res.signingKey().get());
        }
    }
}
```

### Parameters

| Parameter                                  | Type                                       | Required                                   | Description                                |
| ------------------------------------------ | ------------------------------------------ | ------------------------------------------ | ------------------------------------------ |
| `signingKeyId`                             | *String*                                   | :heavy_check_mark:                         | The ID of the signing key to roll back to. |

### Response

**[RollbackSigningKeyResponse](../../models/operations/RollbackSigningKeyResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 401, 403, 404, 409, 422   | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## revoke

Revokes a `verify_only` signing key so that it is no longer trusted for token verification or published in JWKS.
The currently active `signing` key cannot be revoked; promote another key first.

Only revoke a demoted key after all tokens signed with it have expired and no verifiers still rely on it. The API does not enforce a wait because only you know when your verifiers no longer need the old key.

### Example Usage

<!-- UsageSnippet language="java" operationID="RevokeSigningKey" method="post" path="/signing_keys/{signing_key_id}/revoke" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.RevokeSigningKeyResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        RevokeSigningKeyResponse res = sdk.signingKeys().revoke()
                .signingKeyId("<id>")
                .call();

        if (res.signingKey().isPresent()) {
            System.out.println(res.signingKey().get());
        }
    }
}
```

### Parameters

| Parameter                            | Type                                 | Required                             | Description                          |
| ------------------------------------ | ------------------------------------ | ------------------------------------ | ------------------------------------ |
| `signingKeyId`                       | *String*                             | :heavy_check_mark:                   | The ID of the signing key to revoke. |

### Response

**[RevokeSigningKeyResponse](../../models/operations/RevokeSigningKeyResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 401, 403, 404, 409, 422   | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |