# OrganizationCursorPage

A page of organizations from `GET /v1/organizations` with `pagination=cursor`.


## Fields

| Field                                                                                   | Type                                                                                    | Required                                                                                | Description                                                                             |
| --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| `data`                                                                                  | List\<[Organization](../../models/components/Organization.md)>                          | :heavy_check_mark:                                                                      | N/A                                                                                     |
| `cursor`                                                                                | [OrganizationCursorPageCursor](../../models/components/OrganizationCursorPageCursor.md) | :heavy_check_mark:                                                                      | Cursor information for pagination.                                                      |