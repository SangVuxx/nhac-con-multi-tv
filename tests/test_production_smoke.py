"""Tests use a fake transport; no live Auth/Firestore calls."""
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

FILE = Path(__file__).resolve().parents[1] / "infra/firebase/tools/production_smoke.py"
SPEC = importlib.util.spec_from_file_location("production_smoke", FILE)
probe = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(probe)

DENIED = (403, {"error": {"status": "PERMISSION_DENIED",
                          "message": "Missing or insufficient permissions."}})
SIGNUP = (200, {"idToken": "fixture-token", "localId": "fixture-uid"})


class SmokeTest(unittest.TestCase):
    def setUp(self):
        self.config = {
            "project_info": {"project_id": "sample-project", "project_number": "123"},
            "client": [{
                "client_info": {
                    "mobilesdk_app_id": "1:123:android:abcd",
                    "android_client_info": {"package_name": probe.PACKAGE},
                },
                "api_key": [{"current_key": "fixture-key-000000000000"}],
            }],
        }

    def load(self, expected="sample-project"):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "config.json"
            path.write_text(json.dumps(self.config))
            return probe.load_config(path, expected)

    def test_config_exact_match(self):
        self.assertEqual(self.load(), ("sample-project", "fixture-key-000000000000"))

    def test_wrong_project(self):
        with self.assertRaises(probe.ProbeError):
            self.load("wrong-project")

    def test_duplicate_client(self):
        self.config["client"] *= 2
        with self.assertRaises(probe.ProbeError):
            self.load()

    def test_service_account_rejected(self):
        self.config["private_key"] = "fake"
        with self.assertRaises(probe.ProbeError):
            self.load()

    def test_success_and_cleanup(self):
        send = Mock(side_effect=[DENIED, SIGNUP, DENIED, DENIED, (200, {})])
        probe.run("sample-project", "fixture-key", send)
        self.assertEqual(send.call_count, 5)
        calls = send.call_args_list
        self.assertIn("/documents/families/", calls[0].args[0])
        self.assertEqual(calls[2].args[0], calls[0].args[0])
        self.assertEqual(calls[2].kwargs, {"token": "fixture-token"})
        self.assertTrue(calls[3].args[0].endswith("/tvBindings/fixture-uid"))
        self.assertIn("accounts:delete?", calls[4].args[0])
        self.assertEqual(calls[4].args[1], {"idToken": "fixture-token"})

    def test_generic_proxy_403_not_pass(self):
        send = Mock(return_value=(403, {}))
        with self.assertRaises(probe.ProbeError):
            probe.run("sample-project", "fixture-key", send)
        self.assertEqual(send.call_count, 1)

    def test_cleanup_on_unexpected_permission(self):
        send = Mock(side_effect=[DENIED, SIGNUP, (200, {}), (200, {})])
        with self.assertRaises(probe.ProbeError):
            probe.run("sample-project", "fixture-key", send)
        self.assertIn("accounts:delete?", send.call_args.args[0])

    def test_cleanup_on_failed_request(self):
        send = Mock(side_effect=[DENIED, SIGNUP, probe.ProbeError("Connection failed"), (200, {})])
        with self.assertRaises(probe.ProbeError):
            probe.run("sample-project", "fixture-key", send)
        self.assertIn("accounts:delete?", send.call_args.args[0])

    def test_cleanup_failure_not_success(self):
        send = Mock(side_effect=[DENIED, SIGNUP, DENIED, DENIED, (503, {})])
        with self.assertRaisesRegex(probe.ProbeError, "cleanup failed"):
            probe.run("sample-project", "fixture-key", send)


if __name__ == "__main__":
    unittest.main()
