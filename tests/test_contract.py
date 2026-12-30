import copy
import json
import tempfile
import unittest
import uuid
from pathlib import Path
from jsonschema import Draft202012Validator, ValidationError
from reference_processor import COMMAND, POLICY, RECEIPT, SCHEMA, ReferenceTV, NotAuthorized, default_policy

DAY="2026-12-30"; TOMORROW="2026-12-31"; NOW=1798600000
DEVICE_A="f13696c1-8173-491f-bfbd-e17bc2185249"
DEVICE_B="71acda83-00cf-4772-a927-138be5413c65"
ACTOR="parent-a"; OTHER="parent-b"
YT="com.google.android.youtube.tv"; VIDEO="com.example.video"

def envelope(kind,payload=None,*,device=DEVICE_A,rev=None,day=None,issued=NOW,expires=None,key=None):
    e={"schema_version":1,"device_id":device,"command_id":key or str(uuid.uuid4()),"type":kind,
       "payload":{} if payload is None else payload,"issued_at":issued,"expires_at":issued+60 if expires is None else expires}
    if rev is not None: e["expected_policy_revision"]=rev
    if day is not None: e["target_local_date"]=day
    return e

class WireTests(unittest.TestCase):
    def test_json_schemas_are_valid(self):
        for path in SCHEMA.glob("*.schema.json"):
            with self.subTest(path=path.name): Draft202012Validator.check_schema(json.loads(path.read_text()))
    def test_default_policy_is_valid(self):
        POLICY.validate(default_policy())
    def test_grant_requires_tv_date_and_allowed_values(self):
        for cmd in [envelope("GRANT_MINUTES",{"minutes":15}),
                    envelope("GRANT_MINUTES",{"minutes":20},day=DAY),
                    envelope("GRANT_MINUTES",{"minutes":-15},day=DAY),
                    envelope("GRANT_MINUTES",{"minutes":15},day="2026-02-31"),
                    envelope("GRANT_MINUTES",{"minutes":15,"override":True},day=DAY)]:
            with self.subTest(cmd=cmd):
                with self.assertRaises(ValidationError): COMMAND.validate(cmd)
        for n in (15,30,60): COMMAND.validate(envelope("GRANT_MINUTES",{"minutes":n},day=DAY))
    def test_actor_claim_rejected(self):
        cmd=envelope("GET_STATUS");cmd["actor_id"]="forged"
        with self.assertRaises(ValidationError): COMMAND.validate(cmd)
    def test_wrong_version_or_device_rejected(self):
        for cmd in [dict(envelope("GET_STATUS"),schema_version=2),
                    dict(envelope("GET_STATUS"),device_id="TV phòng bé")]:
            with self.assertRaises(ValidationError): COMMAND.validate(cmd)
    def test_update_requires_revision(self):
        with self.assertRaises(ValidationError): COMMAND.validate(envelope("UPDATE_POLICY",{"show_clock":False}))
        COMMAND.validate(envelope("UPDATE_POLICY",{"show_clock":False},rev=0))
    def test_limits_must_be_complete_and_quantized(self):
        cmd=envelope("UPDATE_POLICY",{"daily_limits":{"mon":15}},rev=0)
        with self.assertRaises(ValidationError): COMMAND.validate(cmd)
        values=default_policy()["daily_limits"]; values["mon"]=17
        with self.assertRaises(ValidationError): COMMAND.validate(envelope("UPDATE_POLICY",{"daily_limits":values},rev=0))
    def test_no_pin_or_device_admin_patch(self):
        for patch in [{"pin":"1234"},{"device_admin":True},{"network_shell":"pm"}]:
            with self.assertRaises(ValidationError): COMMAND.validate(envelope("UPDATE_POLICY",patch,rev=0))
    def test_empty_update_rejected(self):
        with self.assertRaises(ValidationError): COMMAND.validate(envelope("UPDATE_POLICY",{},rev=0))
    def test_read_requires_empty_payload(self):
        with self.assertRaises(ValidationError): COMMAND.validate(envelope("GET_STATUS",{"family":"other"}))
    def test_invalid_package(self):
        for value in ("", "android; reboot", "com.example/../video"):
            with self.assertRaises(ValidationError): COMMAND.validate(envelope("SET_APP_ENABLED",{"package":value,"enabled":True},rev=0))
    def test_invalid_command_id(self):
        with self.assertRaises(ValidationError): COMMAND.validate(envelope("GET_STATUS",key="not-uuid"))

class ModelTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.path=Path(self.tmp.name)/"conformance.sqlite"
        self.tv=ReferenceTV(self.path)
        self.tv.seed(DEVICE_A,ACTOR,DAY,catalog={YT,VIDEO,"com.android.settings"})
        self.tv.seed(DEVICE_B,ACTOR,DAY)
    def tearDown(self):
        self.tv.close();self.tmp.cleanup()
    def apply(self,c,actor=ACTOR,day=DAY,now=NOW):
        r=self.tv.execute(c,actor=actor,local_day=day,now=now); RECEIPT.validate(r); return r
    def status(self,device=DEVICE_A,day=DAY,now=NOW):
        return self.apply(envelope("GET_STATUS",device=device,issued=now),day=day,now=now)["data"]
    def test_independent_tv_quota(self):
        self.assertEqual(self.apply(envelope("GRANT_MINUTES",{"minutes":15},day=DAY))["status"],"applied")
        self.assertEqual(self.status()["daily"]["bonus_minutes"],15)
        self.assertEqual(self.status(DEVICE_B)["daily"]["bonus_minutes"],0)
    def test_identical_lan_cloud_retry_counts_once(self):
        cmd=envelope("GRANT_MINUTES",{"minutes":30},day=DAY)
        a=self.apply(cmd)
        b=self.apply(copy.deepcopy(cmd))
        self.assertEqual(a,b)
        self.assertEqual(self.status()["daily"]["bonus_minutes"],30)
    def test_restart_preserves_receipt(self):
        cmd=envelope("GRANT_MINUTES",{"minutes":15},day=DAY)
        receipt=self.apply(cmd)
        self.tv.close();self.tv=ReferenceTV(self.path)
        self.assertEqual(self.apply(cmd),receipt)
        self.assertEqual(self.status()["daily"]["bonus_minutes"],15)
    def test_received_grant_replay_after_expiry(self):
        cmd=envelope("GRANT_MINUTES",{"minutes":60},day=DAY)
        receipt=self.apply(cmd)
        self.assertEqual(self.apply(cmd,now=NOW+80),receipt)
        self.assertEqual(self.status(now=NOW+80)["daily"]["bonus_minutes"],60)
    def test_same_id_changed_payload_rejected(self):
        cmd=envelope("GRANT_MINUTES",{"minutes":15},day=DAY)
        self.apply(cmd);self.assertEqual(self.apply(dict(cmd,payload={"minutes":60}))["reason"],"id_reused")
        self.assertEqual(self.status()["daily"]["bonus_minutes"],15)
    def test_separate_grants_apply(self):
        for m in (15,30): self.apply(envelope("GRANT_MINUTES",{"minutes":m},day=DAY))
        self.assertEqual(self.status()["daily"]["bonus_minutes"],45)
    def test_unauthorized_device_grant_or_read_denied(self):
        for command in [envelope("GET_STATUS",device=DEVICE_B),
                        envelope("GRANT_MINUTES",{"minutes":60},device=DEVICE_B,day=DAY)]:
            with self.assertRaises(NotAuthorized): self.apply(command,actor=OTHER)
        self.assertEqual(self.status(DEVICE_B)["daily"]["bonus_minutes"],0)
    def test_other_authorized_actor_cannot_read_receipt(self):
        self.tv.authorize_controller(DEVICE_A,OTHER)
        cmd=envelope("GRANT_MINUTES",{"minutes":30},day=DAY)
        self.apply(cmd)
        with self.assertRaises(NotAuthorized): self.apply(cmd,actor=OTHER)
        self.assertEqual(self.status()["daily"]["bonus_minutes"],30)
    def test_revoked_controller_no_receipt_access(self):
        self.tv.authorize_controller(DEVICE_A,OTHER)
        cmd=envelope("GRANT_MINUTES",{"minutes":30},day=DAY)
        self.apply(cmd,actor=OTHER);self.tv.revoke_controller(DEVICE_A,OTHER)
        with self.assertRaises(NotAuthorized): self.apply(cmd,actor=OTHER)
    def test_expired_new_grant_does_not_execute(self):
        cmd=envelope("GRANT_MINUTES",{"minutes":60},day=DAY,issued=NOW-70,expires=NOW-1)
        self.assertEqual(self.apply(cmd)["status"],"expired")
        self.assertEqual(self.status()["daily"]["bonus_minutes"],0)
    def test_ttl_end_exclusive(self):
        self.assertEqual(self.apply(envelope("GET_STATUS",issued=NOW-60,expires=NOW))["status"],"expired")
    def test_future_and_excessive_ttl(self):
        self.assertEqual(self.apply(envelope("GET_STATUS",issued=NOW+31))["reason"],"future_timestamp")
        self.assertEqual(self.apply(envelope("GET_STATUS",expires=NOW+121))["reason"],"invalid_ttl")
        self.assertEqual(self.apply(envelope("GET_STATUS",expires=NOW))["reason"],"invalid_ttl")
    def test_target_day_changes_after_midnight(self):
        self.apply(envelope("GRANT_MINUTES",{"minutes":60},day=DAY))
        self.assertEqual(self.apply(envelope("RESET_TODAY",day=DAY),day=TOMORROW)["reason"],"wrong_day")
        self.assertEqual(self.status(day=TOMORROW)["daily"]["bonus_minutes"],0)
    def test_manual_lock_and_free_are_distinct(self):
        self.apply(envelope("SET_MANUAL_LOCK",{"enabled":True},day=DAY))
        self.apply(envelope("FREE_TODAY",day=DAY))
        self.assertTrue(self.status()["daily"]["manual_lock"])
        self.assertTrue(self.status()["free"])
        self.apply(envelope("SET_MANUAL_LOCK",{"enabled":False},day=DAY))
        self.assertFalse(self.status()["daily"]["manual_lock"])
    def test_local_policy_conflict_no_overwrite(self):
        self.tv.local_policy_change(DEVICE_A,{"warning_minutes":3},DAY)
        receipt=self.apply(envelope("UPDATE_POLICY",{"warning_minutes":10},rev=0))
        self.assertEqual((receipt["status"],receipt["policy_revision"]),("conflict",1))
        self.assertEqual(self.status()["policy"]["warning_minutes"],3)
    def test_two_parent_compare_and_swap(self):
        self.tv.authorize_controller(DEVICE_A,OTHER)
        self.assertEqual(self.apply(envelope("UPDATE_POLICY",{"show_clock":False},rev=0))["policy_revision"],1)
        self.assertEqual(self.apply(envelope("UPDATE_POLICY",{"show_clock":True},rev=0),actor=OTHER)["status"],"conflict")
        self.assertFalse(self.status()["policy"]["show_clock"])
    def test_protected_and_unknown_apps_rejected(self):
        for pkg in ("com.android.settings","com.ytguard.tv","vn.nhaccon.multitv.tv","com.unknown.app"):
            with self.subTest(pkg=pkg):
                self.assertEqual(self.apply(envelope("SET_APP_ENABLED",{"package":pkg,"enabled":True},rev=0))["reason"],"unsafe_app")
        self.assertEqual(self.apply(envelope("SET_APP_ENABLED",{"package":VIDEO,"enabled":True},rev=0))["status"],"applied")
        self.assertIn(VIDEO,self.apply(envelope("GET_APPS"))["data"]["enabled_apps"])
    def test_holiday_today_expires(self):
        cmd=envelope("UPDATE_POLICY",{"holiday_mode":"today","holiday_limit":120},rev=0)
        self.assertEqual(self.apply(cmd)["policy_revision"],1)
        self.assertEqual(self.status()["limit_minutes"],120)
        self.assertEqual(self.status(day=TOMORROW)["limit_minutes"],90)
        self.assertEqual(self.status(day=TOMORROW)["policy"]["holiday_mode"],"off")
    def test_reset_preserves_other_settings(self):
        dev=str(uuid.uuid4())
        self.tv.seed(dev,ACTOR,DAY,used_ms=100000)
        self.apply(envelope("GRANT_MINUTES",{"minutes":15},device=dev,day=DAY))
        self.apply(envelope("FREE_TODAY",device=dev,day=DAY))
        self.apply(envelope("SET_MANUAL_LOCK",{"enabled":True},device=dev,day=DAY))
        self.apply(envelope("RESET_TODAY",device=dev,day=DAY))
        daily=self.status(dev)["daily"]
        self.assertEqual(daily["used_ms"],0)
        self.assertEqual(daily["bonus_minutes"],15)
        self.assertTrue(daily["free_today"])
        self.assertTrue(daily["manual_lock"])
    def test_grant_after_overage_matches_original(self):
        dev=str(uuid.uuid4())
        self.tv.seed(dev,ACTOR,DAY,used_ms=100*60000+1)
        self.apply(envelope("GRANT_MINUTES",{"minutes":15},device=dev,day=DAY))
        status=self.status(dev)
        self.assertEqual(status["daily"]["bonus_minutes"],26)
        self.assertGreaterEqual(status["remaining_ms"],15*60000)
    def test_transaction_rolls_back_if_receipt_write_fails(self):
        self.tv.db.execute("CREATE TRIGGER fail_receipt BEFORE INSERT ON receipt BEGIN SELECT RAISE(ABORT, 'simulated disk failure'); END")
        cmd=envelope("GRANT_MINUTES",{"minutes":15},day=DAY)
        import sqlite3
        with self.assertRaises(sqlite3.IntegrityError): self.apply(cmd)
        self.tv.db.execute("DROP TRIGGER fail_receipt")
        self.assertEqual(self.status()["daily"]["bonus_minutes"],0)
        self.apply(cmd)
        self.assertEqual(self.status()["daily"]["bonus_minutes"],15)

if __name__=="__main__":
    unittest.main()
