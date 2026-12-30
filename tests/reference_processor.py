"""SQLite conformance model for v1 commands. NOT Android runtime or production endpoint.

Authentication is an injected trusted actor ID; actual cryptographic
authentication must happen at the transport boundary. The store uses SQLite
transactions to demonstrate durable receipts with mutations; Android must
implement equivalent semantics with the real Store and policy engine.
"""
import copy
import hashlib
import json
import sqlite3
from datetime import date, datetime
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).parent.parent
SCHEMA = ROOT / "contracts" / "v1"
COMMAND = Draft202012Validator(json.loads((SCHEMA / "command.schema.json").read_text()), format_checker=FormatChecker())
RECEIPT = Draft202012Validator(json.loads((SCHEMA / "receipt.schema.json").read_text()), format_checker=FormatChecker())
POLICY = Draft202012Validator(json.loads((SCHEMA / "policy.schema.json").read_text()), format_checker=FormatChecker())

PROTECTED = {
    "vn.nhaccon.multitv.tv", "com.ytguard.tv", "android",
    "com.android.settings", "com.android.tv.settings", "com.android.systemui",
    "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx",
}
DEFAULT_APPS = {"com.google.android.youtube.tv", "com.google.android.youtube.tvkids", "com.google.android.youtube.tvmusic"}
DAYS = ("mon","tue","wed","thu","fri","sat","sun")


class NotAuthorized(Exception):
    """No device state leaked to untrusted actors."""


def default_policy():
    def window(start, end, skip=False):
        return {"enabled": False,"start_minute":start,"end_minute":end,"skip_holiday":skip}
    return {
        "daily_limits":{d:90 for d in DAYS}, "holiday_limit":90, "holiday_mode":"off",
        "blocked_windows":{"bed":window(1260,420),"noon":window(720,810),"study":window(1140,1230,True)},
        "session_minutes":0,"rest_minutes":5,"warning_minutes":5,"popup_seconds":5,
        "show_clock":True,"clock_corner":"top_right","clock_font_size":15,"clock_opacity_percent":90,
        "clock_last_ten_only":False,"expiry_action":"block","sleep_seconds":60,"reminder_index":0,
    }


def canonical(obj):
    return json.dumps(obj, sort_keys=True, separators=(",",":"), ensure_ascii=True, allow_nan=False)


def new_daily(day):
    return {"local_date":day,"used_ms":0,"bonus_minutes":0,"free_today":False,"manual_lock":False}


class ReferenceTV:
    """Durable transaction model, supports multiple simulated independent TVs."""

    def __init__(self, path):
        self.db = sqlite3.connect(path, isolation_level=None)
        self.db.execute("PRAGMA foreign_keys = ON")
        self.db.executescript("""
        CREATE TABLE IF NOT EXISTS device (
          id TEXT PRIMARY KEY, state_json TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS controller (
          device_id TEXT NOT NULL REFERENCES device(id), actor TEXT NOT NULL,
          PRIMARY KEY (device_id, actor));
        CREATE TABLE IF NOT EXISTS receipt (
          device_id TEXT NOT NULL REFERENCES device(id), command_id TEXT NOT NULL,
          actor TEXT NOT NULL, fingerprint TEXT NOT NULL, receipt_json TEXT NOT NULL,
          PRIMARY KEY (device_id, command_id));
        """)

    def close(self):
        self.db.close()

    def seed(self, device, actor, day, *, catalog=None, used_ms=0):
        catalog = sorted(set(DEFAULT_APPS if catalog is None else catalog) - PROTECTED)
        state = {"policy_revision":0,"policy":default_policy(),"holiday_date":None,
                 "daily":new_daily(day),"eligible_apps":catalog,
                 "enabled_apps":sorted(DEFAULT_APPS.intersection(catalog)),
                 "rest_until":0}
        state["daily"]["used_ms"] = used_ms
        POLICY.validate(state["policy"])
        self.db.execute("BEGIN IMMEDIATE")
        try:
            self.db.execute("INSERT INTO device VALUES (?,?)",(device,canonical(state)))
            self.db.execute("INSERT INTO controller VALUES (?,?)",(device,actor))
            self.db.execute("COMMIT")
        except BaseException:
            self.db.execute("ROLLBACK")
            raise

    def authorize_controller(self, device, actor):
        self.db.execute("INSERT INTO controller VALUES (?,?)",(device,actor))

    def revoke_controller(self, device, actor):
        self.db.execute("DELETE FROM controller WHERE device_id=? AND actor=?",(device,actor))

    def _authorized(self, device, actor):
        return self.db.execute("SELECT 1 FROM controller WHERE device_id=? AND actor=?",(device,actor)).fetchone() is not None

    def _load(self, device):
        row = self.db.execute("SELECT state_json FROM device WHERE id=?",(device,)).fetchone()
        if row is None: raise NotAuthorized()
        return json.loads(row[0])

    def _save(self, device, state):
        self.db.execute("UPDATE device SET state_json=? WHERE id=?",(canonical(state),device))

    def _roll(self, s, day):
        if s["daily"]["local_date"] != day:
            s["daily"] = new_daily(day)
        if s["policy"]["holiday_mode"] == "today" and s["holiday_date"] != day:
            s["policy"]["holiday_mode"] = "off"
            s["holiday_date"] = None
            s["policy_revision"] += 1

    def _limit(self, s, day):
        p = s["policy"]
        if p["holiday_mode"] == "extended" or (p["holiday_mode"] == "today" and s["holiday_date"] == day):
            return p["holiday_limit"]
        return p["daily_limits"][DAYS[date.fromisoformat(day).weekday()]]

    def local_policy_change(self, device, patch, day):
        """Simulate a settings edit on the physical TV: same policy revision."""
        self.db.execute("BEGIN IMMEDIATE")
        try:
            s=self._load(device); self._roll(s,day)
            self._apply_patch(s,patch,day)
            self._save(device,s)
            self.db.execute("COMMIT")
        except BaseException:
            self.db.execute("ROLLBACK"); raise

    def _apply_patch(self, s, patch, day):
        new = copy.deepcopy(s["policy"]); new.update(patch)
        POLICY.validate(new)
        if "holiday_mode" in patch:
            s["holiday_date"] = day if patch["holiday_mode"]=="today" else None
        if "session_minutes" in patch:
            s["rest_until"]=0
        s["policy"]=new; s["policy_revision"]+=1

    def _result(self, cmd, s, now, status, reason, data=None):
        r={"schema_version":1,"command_id":cmd["command_id"],"device_id":cmd["device_id"],
           "status":status,"reason":reason,"policy_revision":s["policy_revision"],"finished_at":now}
        if data is not None: r["data"]=data
        RECEIPT.validate(r)
        return r

    def execute(self, cmd, *, actor, now, local_day):
        """Actor is from authenticated transport. now/local_day are trusted TV clock."""
        COMMAND.validate(cmd)
        date.fromisoformat(local_day)
        device, key = cmd["device_id"], cmd["command_id"]
        fingerprint = hashlib.sha256(canonical(cmd).encode()).hexdigest()
        self.db.execute("BEGIN IMMEDIATE")
        try:
            if not self._authorized(device,actor):
                raise NotAuthorized()
            s=self._load(device); self._roll(s,local_day)
            row=self.db.execute("SELECT actor,fingerprint,receipt_json FROM receipt WHERE device_id=? AND command_id=?",(device,key)).fetchone()
            if row:
                # A different controller must not read another controller's receipt.
                if row[0] != actor: raise NotAuthorized()
                if row[1] != fingerprint:
                    result=self._result(cmd,s,now,"rejected","id_reused")
                else:
                    result=json.loads(row[2])
                self._save(device,s)
                self.db.execute("COMMIT"); return result
            result=self._evaluate(cmd,s,now,local_day)
            self._save(device,s)
            self.db.execute("INSERT INTO receipt VALUES (?,?,?,?,?)",(device,key,actor,fingerprint,canonical(result)))
            self.db.execute("COMMIT"); return result
        except BaseException:
            self.db.execute("ROLLBACK"); raise

    def _evaluate(self, cmd, s, now, local_day):
        def r(status="applied", reason="ok", data=None):
            return self._result(cmd,s,now,status,reason,data)
        if not 0 < cmd["expires_at"]-cmd["issued_at"] <= 120:
            return r("rejected","invalid_ttl")
        if cmd["issued_at"] > now+30: return r("rejected","future_timestamp")
        if cmd["expires_at"] <= now: return r("expired","expired")
        if cmd.get("target_local_date",local_day)!=local_day: return r("rejected","wrong_day")
        if cmd.get("expected_policy_revision",s["policy_revision"])!=s["policy_revision"]:
            return r("conflict","revision_conflict")
        t, p, d=cmd["type"],cmd["payload"],s["daily"]
        if t=="GET_STATUS":
            limit=self._limit(s,local_day)
            free=limit==0 or d["free_today"]
            return r(data={"daily":copy.deepcopy(d),"policy":copy.deepcopy(s["policy"]),
                           "limit_minutes":limit,"free":free,
                           "remaining_ms":None if free else max(0,(limit+d["bonus_minutes"])*60000-d["used_ms"])})
        if t=="GET_APPS": return r(data={"eligible_apps":s["eligible_apps"],"enabled_apps":s["enabled_apps"]})
        if t=="UPDATE_POLICY": self._apply_patch(s,p,local_day)
        elif t=="SET_APP_ENABLED":
            pkg=p["package"]
            if pkg in PROTECTED or pkg not in s["eligible_apps"]: return r("rejected","unsafe_app")
            enabled=set(s["enabled_apps"])
            if p["enabled"]: enabled.add(pkg)
            else: enabled.discard(pkg)
            s["enabled_apps"]=sorted(enabled); s["policy_revision"]+=1
        elif t=="GRANT_MINUTES":
            # Mirror original Store.grant: add above both consumed time and bonus.
            base=max(d["bonus_minutes"], (d["used_ms"]+59999)//60000-self._limit(s,local_day))
            d["bonus_minutes"]=base+p["minutes"]
        elif t=="FREE_TODAY": d["free_today"]=True
        elif t=="SET_MANUAL_LOCK": d["manual_lock"]=p["enabled"]
        elif t=="RESET_TODAY": d["used_ms"]=0
        elif t=="END_BREAK": s["rest_until"]=0
        return r()
