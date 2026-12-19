# MCP tools

The following names are planned, not implemented.

## Discovery
- `phone_list`
- `phone_search`
- `phone_tree`
- `phone_stat`
- `phone_storage_info`

## Reading
- `phone_read`
- `phone_read_range`
- `phone_read_metadata`

## Management
- `phone_copy`
- `phone_move`
- `phone_rename`
- `phone_mkdir`
- `phone_write`
- `phone_edit`
- `phone_delete`

## Device
- `phone_status`
- `phone_permissions`
- `phone_ping`

Every tool must declare input and output schemas, enforce provider and device authorization, apply Android storage permissions, and emit a sanitized audit event. Destructive operations require explicit policy handling and recoverability where possible.
