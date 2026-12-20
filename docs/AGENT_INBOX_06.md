# AGENT INBOX 06 — Android

Altro → Sistema → Centro agenti. Uses the existing Jarvis HTTPS server
configuration and encrypted owner token. No separate agent token or OpenAI API.
Read paginated results, filter pending/approved/rejected/all, see source
reference and freshness, record approval/rejection plus optional note.
Review is final for a result and never applies a business change. Changed
or unavailable sources cannot be approved. Historical Scanner PDF warning
requires human verification. No automatic hyperlinks, actions or local DB
imports from agent text. No local result cache or notification subscription.
Refresh after uncertain network response; server review is idempotent.
Deploy matching backend after migration 20261217_0006 before this APK.
Android compile, rotation, transport interruption and real-device validation
required. Branch includes DATA CORE and FILE VAULT but not Ultron PR #90.
