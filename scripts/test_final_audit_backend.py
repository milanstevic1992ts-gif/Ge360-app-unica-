import unittest
from final_audit_backend import NoRedirect, normalize_origin, run_audit

HEADERS = {"X-GE360-Protocol": "2", "X-GE360-Api-Version": "1"}


class FakeClient:
    def __init__(self, public_private=False, model_present=True, good_token=True):
        self.public_private = public_private
        self.model_present = model_present
        self.good_token = good_token
        self.calls = []

    def get(self, path, token=None):
        self.calls.append((path, token))
        if path.endswith("/health"):
            return 200, HEADERS, {"status": "ok", "database": "up"}
        if path.endswith("/ready"):
            return 200, HEADERS, {"status": "ready", "database": "up"}
        if self.public_private and token is None:
            return 200, HEADERS, {}
        if token != "test-token" or not self.good_token:
            return 401, {}, {}
        if path.endswith("/state"):
            return 200, HEADERS, {"modules": []}
        return 200, HEADERS, {
            "provider": "ollama", "enabled": True, "reachable": True,
            "defaultModel": "test:1", "models": [{"name": "test:1"}] if self.model_present else []
        }


class FinalAuditBackendTest(unittest.TestCase):
    def test_https_origin(self):
        self.assertEqual(normalize_origin("https://example.test:8443/"), "https://example.test:8443")

    def test_reject_unsafe_origins(self):
        for origin in ("http://example.test", "https://user:pass@example.test",
                       "https://example.test/path", "https://example.test?token=x",
                       "https://example.test#fragment", "https://example.test:99999"):
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                normalize_origin(origin)

    def test_no_redirect(self):
        self.assertIsNone(NoRedirect().redirect_request(None, None, 302, "", {}, "https://other.test"))

    def test_success(self):
        result = run_audit(FakeClient(), "test-token")
        self.assertEqual(len(result), 8)
        self.assertTrue(all(v == "PASS" for v in result.values()))

    def test_open_private_endpoint_blocks_real_token(self):
        client = FakeClient(public_private=True)
        result = run_audit(client, "test-token")
        self.assertEqual(result["sync_anonymous_denied"], "FAIL")
        self.assertEqual(result["sync_authenticated"], "BLOCKED")
        self.assertNotIn("test-token", [token for _, token in client.calls])

    def test_missing_model(self):
        result = run_audit(FakeClient(model_present=False), "test-token")
        self.assertEqual(result["ollama_configured_model"], "FAIL")

    def test_bad_real_token(self):
        result = run_audit(FakeClient(good_token=False), "test-token")
        self.assertEqual(result["sync_authenticated"], "FAIL")

    def test_connection_error(self):
        class Down:
            def get(self, path, token=None):
                raise OSError("private diagnostic detail")
        result = run_audit(Down(), "test-token")
        self.assertEqual(result["health_database"], "FAIL")
        self.assertEqual(result["sync_authenticated"], "BLOCKED")


if __name__ == "__main__":
    unittest.main()
