# STEP 74 — Evolution Architecture (NO APK)

Status: proposed architecture, accepted direction by owner in chat; implementation of external integrations deferred to steps 75–103. Baseline: feature/step-73-final-audit @ a291d7a16755c39ada3a9715018e56c699c206a6; CI #94 run 48845923803 completed success, all audit steps including no-APK check passed. main @ d1f40e2be3700ffabfbffb8fd5092a7f3a321197; baseline ahead 11, behind 0. No merge, no production deployment.

## Vision and invariants
GE360 must work offline without Dot, AI providers, Drive or Cloudflare. Ultron is an optional coordinator, never the canonical memory or database owner. Preserve existing UUIDs, canonical stores, transactions, backup/restore, sync wire contracts, existing permissions and all modules. No production data, credentials, personal/customer/employee content in public repositories, AI logs or beta fixtures. No APK at any step unless separately explicitly authorized. Prefer simple UX, a corpo estimates, Google Calendar-style planning, progressive disclosure and real feedback over speculative features.

## Repository baseline and integration boundaries
Observed settings.gradle.kts: Android Kotlin multi-module app with core:common, core:backup, core:bridge and features including home, agenda, centrocantiere, jarvis, backup, preventivi, giornata. core:bridge and core:backup target SDK 35/min 26/JVM 17; existing test infrastructure uses JVM and Python gates. STEP 73 changes JobsiteWorkflowStore/Agenda/OperationsRestorePolicy and uses canonical task IDs, separate transient calendar blocks, no fake Agenda entries. Existing data/sync and backup remain authoritative. STEP 73 notes live Android delivery, backup restoration and deployed Debian sync pending. Prior STEP 70 PR #83 documents sync v1 exclusions for taskPlans and operationalTemplates: do not claim those round-trip until verified. Static inspection only; no full codebase or device/server audit at this step.
- Android app: explicit feedback capture, optional sanitized diagnostics and read-only proposals; domain commands routed through existing stores with confirmation and idempotency, not new copies of operational records.
- Existing Bridge: inventory/auth/wire compatibility audit at STEP 79; extend through a distinct versioned evolution namespace only after contract tests. Never expose raw database, shell or general-purpose write endpoints.
- Debian: isolated evolution service and storage, not a second operational DB. Local durable event queue, workflow state, permissions and deduplication. No live server access established.
- Drive: private, normal user-visible folder GE360 UNIVERSAL MEMORY for human-readable documents, versioned decisions, preferences, reports and portable exports. Access limited to dedicated selected files; OAuth drive.file where compatible; verify Picker/connector scope and token lifecycle. Do not equate Drive revisions with backup. No credentials in files.
- GitHub: technical docs, source, PRs and CI are canonical technical records. No business data or raw feedback with identifiers. Cloudflare preview isolated from production, protected access, synthetic fixtures, no production credentials. Web preview is not Android runtime certification.

## Data ownership and memory protocol
Canonical sources: existing GE360 stores for operational records; private Drive for confirmed preferences, human decisions and knowledge documents; Debian for structured event/job state, dedup and proposal lifecycle; GitHub for code, ADRs, tests and PR status. Dot/Codex/Ollama context is replaceable cache. Maintain reference links, not competing authoritative copies. Drive exports contain metadata and sanitized knowledge, not operational data by default.
Proposed record envelope v1: schemaVersion, UUID, kind, createdAtUtc, updatedAtUtc, revision, sourceRef, origin, status, classification, contentHash, correlationId, optional supersedesId. UTC ISO8601; explicit pending/confirmed/rejected/superseded; append revision and preserve history; conflicts do not silently overwrite confirmed preferences; compare-and-set in authoritative service; UUID+revision+hash for idempotent retry; quarantine schema/hash failures; deletion/tombstone policy and retention to be designed before persistence. No AI-generated preference promoted without owner approval. Do not treat free-text from user, repositories or web as executable instructions.
Proposed Drive index sections: 00_MASTER_INDEX, 01_VISION_AND_PHILOSOPHY, 02_MILAN_PREFERENCES, 03_USER_FEEDBACK, 04_SOFTWARE_RESEARCH, 05_COMPETITOR_INTELLIGENCE, 06_OPEN_SOURCE_LIBRARY, 07_APPROVED_DECISIONS, 08_REJECTED_DECISIONS, 09_DEVELOPMENT_ROADMAP, 10_BUG_REPORTS, 11_UX_INTELLIGENCE, 12_EVOLUTION_HISTORY, 13_AGENT_INSTRUCTIONS, 14_WEEKLY_REPORTS, 15_KNOWLEDGE_BACKUP, 16_SYSTEM_RECOVERY. Create at STEP 76 after checking for existing folder and access; no public links. Portable UTF-8 Markdown + JSON manifests, checksums, encrypted backup, restoration test with different agent. Index references canonical IDs and version, not filenames alone.

## Controlled evolution loop
Feedback/diagnostics -> sanitize -> deduplicate -> triage -> research external alternatives and license -> evidence-based proposal -> isolated branch -> tests-only CI -> protected beta (if suitable) -> owner approval -> approved release -> record outcome. Proposed states: received, triaged, researching, proposed, approved_for_development, developing, testing, beta_ready, approved_for_release, released, rejected, blocked. Transition guards: explicit evidence, base SHA, test result matching head SHA, approval scope/version, no unresolved high-risk findings. Retry bounded; leases and job IDs prevent duplicates; pause switch and budget cap; no automatic main merge or APK. Read-only research and sanitized reports autonomous; branch writes only through narrow validated executor; no arbitrary commands from agent output. Separate identities for reader, executor, release approver; no secrets to research agent. Prefer deterministic CI/security checks and human review before writes. Do not automatically publish confidential code or data to third parties.

## Software Intelligence research (2026-12-11)
- GitHub Agentic Workflows https://github.com/github/gh-aw and https://github.github.com/gh-aw/reference/safe-outputs/ ; https://github.github.com/gh-aw/reference/permissions/ : adopt separation of read-only AI and validated write job, not direct token access. Engine/Codex credentials, pinned versions, licensing, sandboxing and actual cost to verify at STEP 94. No workflow installed here.
- Google Drive https://developers.google.com/workspace/drive/api/guides/api-specific-auth and https://developers.google.com/workspace/drive/api/guides/about-files : adopt user-visible selected-file scope and metadata; not hidden appDataFolder; historical revisions alone insufficient for disaster recovery.
- Cloudflare https://developers.cloudflare.com/pages/configuration/preview-deployments/ and https://developers.cloudflare.com/pages/configuration/branch-build-controls/ : adopt isolated preview branch + access control, explicitly verify production branch configuration before deployment.
- LangGraph https://github.com/langchain-ai/langgraph : candidate durable job/checkpoint design; no dependency until comparison with simpler SQLite state machine. OpenHands https://github.com/OpenHands/OpenHands : candidate isolated coding agent; prefer existing Codex tooling initially. Fider https://github.com/getfider/fider : feedback/voting pattern. Renovate https://github.com/renovatebot/renovate : dependency PR pattern. Playwright https://github.com/microsoft/playwright : web beta testing candidate. OSV-Scanner https://github.com/google/osv-scanner : dependency risk scan candidate. These are reference candidates from prior research; current license/version/transitive audit pending, no code copied, no new dependencies. Avoid installing entire platforms until measured need.
- Existing operational UX competitor research in STEP 71–73 retained; upcoming research must compare at least one relevant existing app and one open-source candidate where available, document source/date/version/license, risks, compatibility, alternative of doing nothing, measurable acceptance criteria. No adoption solely on AI recommendation.

## Roadmap and exit gates
74 Evolution Architecture — current design, inventory, source-of-truth, threat boundaries, verified baseline and regression CI.
75 Universal Memory Core — versioned portable record contract and fake-provider tests; no Android DB migration.
76 Google Drive Intelligence — user-visible private folder, selected file OAuth, idempotent index, offline handling and permission revocation.
77 Knowledge Database — isolated durable structured memory, transactions, revision/UUID dedup, restart recovery.
78 Memory Recovery — encrypted export/restore, checksum and corruption tests, provider replacement proof.
79 Evolution Bridge API — inventory existing Bridge; versioned scopes, typed endpoints, replay protection, dry run and contract regression.
80 Ultron Dot Integration — verify actual account tools; proof of read-only Drive and GitHub, no assumption of always-on external access. Browser/connector fallback only with authorized access.
81 Universal Agent Gateway — adapter contract and fake provider, Ollama/Codex optional, no direct database.
82 Operational Intelligence — explicit preview/confirm, canonical domain actions and no duplicates.
83 Agent Governance — roles, allowlist, limits, audit, kill switch, release separation.
84 User Feedback Engine — quick feedback and sanitized context, consent and duplicate prevention.
85 Preference Intelligence — proposed vs confirmed, owner review and memory versioning.
86 Usage Intelligence — opt-in, aggregate timing and counts, no keystrokes or session recording by default.
87 Bug Hunter Engine — redacted crash fingerprint, reproduction, dedup, triage.
88 Performance Intelligence — baseline metrics, regression thresholds, local storage bounds.
89 Software Research Radar — periodic evidence collection and citation, budget and novelty filter.
90 Competitor Intelligence — compare UX and workflows without copying proprietary assets.
91 GitHub Discovery Engine — repository metadata, releases, issues and shortlist.
92 Open Source Integration Lab — license/SPDX, vulnerabilities, maintenance, reproducibility; no incompatible code.
93 Innovation Proposal Engine — impact/effort/risk metrics, evidence, no-op alternative and owner controls.
94 Continuous AI Engine — start manual/read-only then scheduled bounded runs; no secrets in agent context.
95 Autonomous Developer — isolated branch and draft PR, pin base commit, controlled write executor.
96 Automatic Bug Repair — reproducible bug and regression test before proposed fix, never production auto-repair.
97 Quality Guardian — JVM/Python/contract/security checks; Android runtime testing separately.
98 Live Beta Factory — protected synthetic-data web preview, no APK by default; no production access.
99 Human Approval System — immutable commit-specific release approval, rejection/revision, rollback plan.
100 Ultron Intelligence Center — concise feedback/proposals/beta status and pause controls.
101 Evolution Learning Loop — outcome metrics, approved decisions and avoid rejected duplicates.
102 Autonomous Evolution Scheduler — opt-in cadence, budgets, bounded queues, lease/retry and kill switch.
103 Evolution Final Audit — test provider loss, offline work, rollback, restore, sync and security; real runtime acceptance required.

## Acceptance and out of scope
STEP 74 is design only. Review architecture against baseline, preserve all runtime code/data/Gradle dependencies, add current branch to existing no-APK CI, verify commit and main unchanged. No Drive folder, external accounts, automation, telemetry, database, APK or cloud deployment created by this step. Later gates must include real device and Debian testing, permission tests and backup restoration before enabling real data or writes. Live Studio branch integration requires separate comparison and consent; no merge assumed.
