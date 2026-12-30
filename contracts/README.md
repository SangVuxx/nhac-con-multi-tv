# Wire contract v1 (M1 draft)

These JSON Schema files define a portable **draft** used by TV, Mobile and Cloud. This is not a deployed API. The Python SQLite reference model under `tests/` proves command semantics and does not grant any network access. Production transport must authenticate and authorize an actor and device **before** calling the command processor; the actor is derived from session/credential, never from a request claim.

## Command
- `command_id`: lowercase UUID, generated once per user operation. A LAN→Cloud fallback **reuses exactly the same command**, including ID, target, dates, timestamps and payload. A changed operation needs a new UUID.
- `device_id`: UUID of a single TV. Never infer it from the name/IP.
- `issued_at`, `expires_at`: Unix seconds. Maximum lifetime 120s, maximum future skew 30s. TV rejects expired commands; a known identical prior receipt is returned to an authorized actor even if the TTL has passed.
- For config changes, require compare-and-swap `expected_policy_revision`; a local TV change must also increment the revision.
- For daily commands, require `target_local_date` in YYYY-MM-DD, based on the TV's snapshot, not the phone's timezone.
- `UPDATE_POLICY` supports a strict patch at the top level. Nested groups (seven daily limits and three windows) must be complete when present. This avoids partially overwriting a group. Local PIN or Android system rights are **not** remote command fields.
- `SET_APP_ENABLED` only accepts a package in the TV's verified eligible catalog. The TV must re-evaluate safety.
- Read and write command types use identical envelope validation. Transport may implement reads as a separate authenticated snapshot endpoint in a later version.

## Receipt
The terminal receipt includes command ID, device ID, revision, finished time and outcome. Only `applied` means that the TV committed the operation. A server forwarding notification is not proof of application. Pending/transport offline/timeout are UI states, not TV receipts. Identity, type and exact canonical content are tested before replay. A completed transaction stores the command fingerprint, actor and receipt **atomically** with any mutation; retry/reboot must not repeat a grant. An authorized actor reusing a command UUID with different content gets `id_reused` without mutation. An unauthorized actor receives no state information; authentication errors should be handled before returning a receipt. Expiry skew/TTL are not validated by schema alone and must be checked by processor. LAN-only pairing, TLS/identity, cloud auth and credential storage are separate tasks.

## Reference validation
```sh
python -m pip install -r tests/requirements.txt
python -m unittest discover -s tests -v
```

JSON schema is shared version 1. Code generation: `python contracts/generate_schemas.py`. CI verifies generated files are up to date. Breaking change requires a new schema version.
