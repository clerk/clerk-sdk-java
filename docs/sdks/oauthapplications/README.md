# OauthApplications

## Overview

### Available Operations

* [list](#list) - Get a list of OAuth applications for an instance
* [create](#create) - Create an OAuth application
* [get](#get) - Retrieve an OAuth application by ID
* [update](#update) - Update an OAuth application
* [delete](#delete) - Delete an OAuth application
* [uploadLogo](#uploadlogo) - Upload a logo for the OAuth application
* [rotateSecret](#rotatesecret) - Rotate the client secret of the given OAuth application
* [revokeToken](#revoketoken) - Revoke an OAuth application token

## list

This request returns the list of OAuth applications for an instance.
Results can be paginated using the optional `limit` and `offset` query parameters.
The OAuth applications are ordered by descending creation date.
Most recent OAuth applications will be returned first.

### Example Usage

<!-- UsageSnippet language="java" operationID="ListOAuthApplications" method="get" path="/oauth_applications" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.ListOAuthApplicationsRequest;
import com.clerk.backend_api.models.operations.ListOAuthApplicationsResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        ListOAuthApplicationsRequest req = ListOAuthApplicationsRequest.builder()
                .build();

        ListOAuthApplicationsResponse res = sdk.oauthApplications().list()
                .request(req)
                .call();

        if (res.oAuthApplications().isPresent()) {
            System.out.println(res.oAuthApplications().get());
        }
    }
}
```

### Parameters

| Parameter                                                                               | Type                                                                                    | Required                                                                                | Description                                                                             |
| --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| `request`                                                                               | [ListOAuthApplicationsRequest](../../models/operations/ListOAuthApplicationsRequest.md) | :heavy_check_mark:                                                                      | The request object to use for the request.                                              |

### Response

**[ListOAuthApplicationsResponse](../../models/operations/ListOAuthApplicationsResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 403, 422             | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## create

Creates a new OAuth application with the given name and callback URL for an instance.
The callback URL must be a valid URL.
All URL schemes are allowed such as `http://`, `https://`, `myapp://`, etc...

To pre-register a client identified by a Client ID Metadata Document (CIMD), set
`client_id_metadata_document_url` instead. This requires the new OAuth provider. Only `name` and `scopes` may
change it: the metadata document defines the redirect URIs, and Clerk makes the client public with the consent
screen and PKCE, without device authorization or token exchange. A request that asks for anything else, such as
redirect URIs or `consent_screen_enabled: false`, is rejected. When the instance
already has an implicitly provisioned client for the URL, that client becomes pre-registered and keeps its
stored metadata, and its existing scopes unless `scopes` is non-empty. For a new client, the metadata document is fetched before the response is returned. If the
fetch fails, the client is still registered and `client_id_metadata_document_details.metadata_status` is
`error`. CIMD clients are public and never have a client secret.

### Example Usage

<!-- UsageSnippet language="java" operationID="CreateOAuthApplication" method="post" path="/oauth_applications" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.CreateOAuthApplicationRequestBody;
import com.clerk.backend_api.models.operations.CreateOAuthApplicationResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        CreateOAuthApplicationRequestBody req = CreateOAuthApplicationRequestBody.builder()
                .clientIdMetadataDocumentUrl("https://mcp-client.example.com/oauth/client-metadata.json")
                .scopes("profile email public_metadata")
                .build();

        CreateOAuthApplicationResponse res = sdk.oauthApplications().create()
                .request(req)
                .call();

        if (res.oAuthApplicationWithSecret().isPresent()) {
            System.out.println(res.oAuthApplicationWithSecret().get());
        }
    }
}
```

### Parameters

| Parameter                                                                                         | Type                                                                                              | Required                                                                                          | Description                                                                                       |
| ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| `request`                                                                                         | [CreateOAuthApplicationRequestBody](../../models/operations/CreateOAuthApplicationRequestBody.md) | :heavy_check_mark:                                                                                | The request object to use for the request.                                                        |

### Response

**[CreateOAuthApplicationResponse](../../models/operations/CreateOAuthApplicationResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 403, 422             | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## get

Fetches the OAuth application whose ID matches the provided `id` in the path.

### Example Usage

<!-- UsageSnippet language="java" operationID="GetOAuthApplication" method="get" path="/oauth_applications/{oauth_application_id}" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.GetOAuthApplicationResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        GetOAuthApplicationResponse res = sdk.oauthApplications().get()
                .oauthApplicationId("<id>")
                .call();

        if (res.oAuthApplication().isPresent()) {
            System.out.println(res.oAuthApplication().get());
        }
    }
}
```

### Parameters

| Parameter                       | Type                            | Required                        | Description                     |
| ------------------------------- | ------------------------------- | ------------------------------- | ------------------------------- |
| `oauthApplicationId`            | *String*                        | :heavy_check_mark:              | The ID of the OAuth application |

### Response

**[GetOAuthApplicationResponse](../../models/operations/GetOAuthApplicationResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 403, 404                  | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## update

Updates an existing OAuth application.

For a client identified by a Client ID Metadata Document (`client_id_metadata_document` is true), only
`name` and `scopes` can be updated. Its metadata document and Clerk define the other values, and a request
that would change one of them is rejected. An empty `scopes`
value resets the client to the instance's default scopes.

### Example Usage

<!-- UsageSnippet language="java" operationID="UpdateOAuthApplication" method="patch" path="/oauth_applications/{oauth_application_id}" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.UpdateOAuthApplicationRequestBody;
import com.clerk.backend_api.models.operations.UpdateOAuthApplicationResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        UpdateOAuthApplicationResponse res = sdk.oauthApplications().update()
                .oauthApplicationId("<id>")
                .requestBody(UpdateOAuthApplicationRequestBody.builder()
                    .scopes("profile email public_metadata private_metadata")
                    .build())
                .call();

        if (res.oAuthApplication().isPresent()) {
            System.out.println(res.oAuthApplication().get());
        }
    }
}
```

### Parameters

| Parameter                                                                                         | Type                                                                                              | Required                                                                                          | Description                                                                                       |
| ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| `oauthApplicationId`                                                                              | *String*                                                                                          | :heavy_check_mark:                                                                                | The ID of the OAuth application to update                                                         |
| `requestBody`                                                                                     | [UpdateOAuthApplicationRequestBody](../../models/operations/UpdateOAuthApplicationRequestBody.md) | :heavy_check_mark:                                                                                | N/A                                                                                               |

### Response

**[UpdateOAuthApplicationResponse](../../models/operations/UpdateOAuthApplicationResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 403, 404, 422        | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## delete

Deletes the given OAuth application.
This is not reversible.

Deleting a client identified by a Client ID Metadata Document removes it from the instance's pre-registered
clients and revokes its tokens. Unless the instance only allows pre-registered clients, the client's next
OAuth flow provisions it again as an implicitly allowed client.

### Example Usage

<!-- UsageSnippet language="java" operationID="DeleteOAuthApplication" method="delete" path="/oauth_applications/{oauth_application_id}" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.DeleteOAuthApplicationResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        DeleteOAuthApplicationResponse res = sdk.oauthApplications().delete()
                .oauthApplicationId("<id>")
                .call();

        if (res.deletedObject().isPresent()) {
            System.out.println(res.deletedObject().get());
        }
    }
}
```

### Parameters

| Parameter                                 | Type                                      | Required                                  | Description                               |
| ----------------------------------------- | ----------------------------------------- | ----------------------------------------- | ----------------------------------------- |
| `oauthApplicationId`                      | *String*                                  | :heavy_check_mark:                        | The ID of the OAuth application to delete |

### Response

**[DeleteOAuthApplicationResponse](../../models/operations/DeleteOAuthApplicationResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 403, 404                  | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## uploadLogo

Set or replace an OAuth application's logo by uploading an image file.
This endpoint uses the `multipart/form-data` request content type and accepts a file of image type.
The file size cannot exceed 10MB.
Only the following file content types are supported: `image/jpeg`, `image/png`, `image/gif`, `image/webp`.
Clients identified by a Client ID Metadata Document don't support custom logos. Their `client_image_url` is
the logo Clerk imports from the metadata document's `logo_uri`.

### Example Usage

<!-- UsageSnippet language="java" operationID="UploadOAuthApplicationLogo" method="put" path="/oauth_applications/{oauth_application_id}/logo" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.UploadOAuthApplicationLogoResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        UploadOAuthApplicationLogoResponse res = sdk.oauthApplications().uploadLogo()
                .oauthApplicationId("<id>")
                .call();

    }
}
```

### Parameters

| Parameter                                                                                                            | Type                                                                                                                 | Required                                                                                                             | Description                                                                                                          |
| -------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| `oauthApplicationId`                                                                                                 | *String*                                                                                                             | :heavy_check_mark:                                                                                                   | The ID of the OAuth application for which to upload a logo                                                           |
| `requestBody`                                                                                                        | [Optional\<UploadOAuthApplicationLogoRequestBody>](../../models/operations/UploadOAuthApplicationLogoRequestBody.md) | :heavy_minus_sign:                                                                                                   | N/A                                                                                                                  |

### Response

**[UploadOAuthApplicationLogoResponse](../../models/operations/UploadOAuthApplicationLogoResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 403, 404, 413, 422   | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## rotateSecret

Rotates the OAuth application's client secret.
When the client secret is rotated, make sure to update it in authorized OAuth clients.
Clients identified by a Client ID Metadata Document are public and have no client secret to rotate.

### Example Usage

<!-- UsageSnippet language="java" operationID="RotateOAuthApplicationSecret" method="post" path="/oauth_applications/{oauth_application_id}/rotate_secret" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.RotateOAuthApplicationSecretResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        RotateOAuthApplicationSecretResponse res = sdk.oauthApplications().rotateSecret()
                .oauthApplicationId("<id>")
                .call();

        if (res.oAuthApplicationWithSecret().isPresent()) {
            System.out.println(res.oAuthApplicationWithSecret().get());
        }
    }
}
```

### Parameters

| Parameter                                                             | Type                                                                  | Required                                                              | Description                                                           |
| --------------------------------------------------------------------- | --------------------------------------------------------------------- | --------------------------------------------------------------------- | --------------------------------------------------------------------- |
| `oauthApplicationId`                                                  | *String*                                                              | :heavy_check_mark:                                                    | The ID of the OAuth application for which to rotate the client secret |

### Response

**[RotateOAuthApplicationSecretResponse](../../models/operations/RotateOAuthApplicationSecretResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 403, 404, 422             | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |

## revokeToken

Revoke both OAuth access token and refresh token for the associated grant for the given OAuth application.
The request may specify either token.
JWT access tokens cannot be revoked.

### Example Usage

<!-- UsageSnippet language="java" operationID="RevokeOAuthApplicationToken" method="post" path="/oauth_applications/{oauth_application_id}/revoke_token" -->
```java
package hello.world;

import com.clerk.backend_api.Clerk;
import com.clerk.backend_api.models.errors.ClerkErrors;
import com.clerk.backend_api.models.operations.RevokeOAuthApplicationTokenRequestBody;
import com.clerk.backend_api.models.operations.RevokeOAuthApplicationTokenResponse;
import java.lang.Exception;

public class Application {

    public static void main(String[] args) throws ClerkErrors, Exception {

        Clerk sdk = Clerk.builder()
                .bearerAuth(System.getenv().getOrDefault("BEARER_AUTH", ""))
            .build();

        RevokeOAuthApplicationTokenResponse res = sdk.oauthApplications().revokeToken()
                .oauthApplicationId("<id>")
                .requestBody(RevokeOAuthApplicationTokenRequestBody.builder()
                    .token("<value>")
                    .build())
                .call();

        // handle response
    }
}
```

### Parameters

| Parameter                                                                                                   | Type                                                                                                        | Required                                                                                                    | Description                                                                                                 |
| ----------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| `oauthApplicationId`                                                                                        | *String*                                                                                                    | :heavy_check_mark:                                                                                          | The ID of the OAuth application for which to revoke the token                                               |
| `requestBody`                                                                                               | [RevokeOAuthApplicationTokenRequestBody](../../models/operations/RevokeOAuthApplicationTokenRequestBody.md) | :heavy_check_mark:                                                                                          | N/A                                                                                                         |

### Response

**[RevokeOAuthApplicationTokenResponse](../../models/operations/RevokeOAuthApplicationTokenResponse.md)**

### Errors

| Error Type                | Status Code               | Content Type              |
| ------------------------- | ------------------------- | ------------------------- |
| models/errors/ClerkErrors | 400, 403, 404, 422        | application/json          |
| models/errors/SDKError    | 4XX, 5XX                  | \*/\*                     |