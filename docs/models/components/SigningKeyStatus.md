# SigningKeyStatus

Current lifecycle status of the signing key:
- `signing`: actively signs new tokens and verifies existing tokens.
- `verify_only`: published in JWKS to verify existing tokens, but does not sign new tokens.
- `revoked`: no longer trusted for verification (returned on revoke responses; excluded from list responses).

## Example Usage

```java
import com.clerk.backend_api.models.components.SigningKeyStatus;

SigningKeyStatus value = SigningKeyStatus.SIGNING;
```


## Values

| Name          | Value         |
| ------------- | ------------- |
| `SIGNING`     | signing       |
| `VERIFY_ONLY` | verify_only   |
| `REVOKED`     | revoked       |