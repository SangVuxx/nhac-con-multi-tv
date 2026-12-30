"""Generate canonical v1 wire schemas. Run after intentional protocol changes."""
import json
from pathlib import Path

OUT = Path(__file__).parent / "v1"
OUT.mkdir(exist_ok=True)
DRAFT = "https://json-schema.org/draft/2020-12/schema"
UUID = {"type": "string", "format": "uuid", "pattern": "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"}
DATE = {"type": "string", "format": "date", "pattern": "^[0-9]{4}-[0-9]{2}-[0-9]{2}$"}
STAMP = {"type": "integer", "minimum": 0, "maximum": 253402300799}
REV = {"type": "integer", "minimum": 0, "maximum": 9007199254740991}

def obj(properties, required=(), **extra):
    return {"type": "object", "properties": properties, "required": list(required), "additionalProperties": False, **extra}

def enum(*values):
    return {"enum": list(values)}

def integer(lo, hi, step=1):
    return {"type": "integer", "minimum": lo, "maximum": hi, "multipleOf": step}

BOOL = {"type": "boolean"}
LIMIT = integer(0, 360, 15)
MINUTE = integer(0, 1425, 15)
DAYS = ("mon", "tue", "wed", "thu", "fri", "sat", "sun")
WINDOW = obj({"enabled": BOOL, "start_minute": MINUTE, "end_minute": MINUTE, "skip_holiday": BOOL},
             ("enabled", "start_minute", "end_minute", "skip_holiday"))
POLICY_PROPERTIES = {
    "daily_limits": obj({d: LIMIT for d in DAYS}, DAYS),
    "holiday_limit": LIMIT,
    "holiday_mode": enum("off", "today", "extended"),
    "blocked_windows": obj({w: WINDOW for w in ("bed", "noon", "study")}, ("bed", "noon", "study")),
    "session_minutes": enum(0, 15, 30, 45, 60),
    "rest_minutes": enum(1, 3, 5, 10),
    "warning_minutes": enum(0, 3, 5, 10),
    "popup_seconds": enum(3, 5, 8, 10),
    "show_clock": BOOL,
    "clock_corner": enum("top_right", "bottom_right", "bottom_left", "top_left"),
    "clock_font_size": enum(15, 19),
    "clock_opacity_percent": enum(30, 60, 90),
    "clock_last_ten_only": BOOL,
    "expiry_action": enum("block", "auto_home", "soft_only"),
    "sleep_seconds": enum(0, 30, 60),
    "reminder_index": integer(-1, 9),
}
PATCH = obj(POLICY_PROPERTIES, minProperties=1)
# Envelope deliberately has no actor_id claim: each authenticated transport supplies it.
common = {
    "schema_version": {"const": 1},
    "command_id": UUID, "device_id": UUID, "issued_at": STAMP, "expires_at": STAMP
}
empty = obj({})
variants = {
    "GET_STATUS": (empty, False, False),
    "GET_APPS": (empty, False, False),
    "UPDATE_POLICY": (PATCH, True, False),
    "SET_APP_ENABLED": (obj({"package": {"type": "string", "minLength": 1, "maxLength": 255,
                                           "pattern": "^[A-Za-z0-9_]+(?:[.][A-Za-z0-9_]+)+$"},
                             "enabled": BOOL}, ("package", "enabled")), True, False),
    "GRANT_MINUTES": (obj({"minutes": enum(15, 30, 60)}, ("minutes",)), False, True),
    "FREE_TODAY": (empty, False, True),
    "SET_MANUAL_LOCK": (obj({"enabled": BOOL}, ("enabled",)), False, True),
    "RESET_TODAY": (empty, False, True),
    "END_BREAK": (empty, False, True),
}
schemas = []
for kind,(payload,revision,dated) in variants.items():
    fields = {**common, "type":{"const":kind}, "payload":payload}
    if revision: fields["expected_policy_revision"]=REV
    if dated: fields["target_local_date"]=DATE
    schemas.append(obj(fields, fields))
command={"$schema":DRAFT,"title":"Multi-TV command v1","oneOf":schemas}
receipt={"$schema":DRAFT,"title":"Multi-TV terminal receipt v1",
    **obj({"schema_version":{"const":1}, "command_id":UUID, "device_id":UUID,
        "status":enum("applied","rejected","expired","conflict"),
        "policy_revision":REV, "finished_at":STAMP,
        "reason":enum("ok","expired","future_timestamp","invalid_ttl","wrong_day","revision_conflict","id_reused","unsafe_app","not_authorized"),
        "data":{"type":"object"}},
        ("schema_version","command_id","device_id","status","policy_revision","finished_at","reason"))}
policy={"$schema":DRAFT,"title":"Multi-TV policy v1",**obj(POLICY_PROPERTIES, POLICY_PROPERTIES)}
for name,schema in (("command.schema.json",command),("receipt.schema.json",receipt),("policy.schema.json",policy)):
    (OUT/name).write_text(json.dumps(schema, indent=2, ensure_ascii=False)+"\n", encoding="utf-8")
