#!/usr/bin/env bash
set -euo pipefail

# La scheda cantiere deve sempre mostrare incassato, speso e quanto manca, letti
# dal registro spese del cantiere, e arrivare alla checklist.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APP="$ROOT/app/src/main/java/it/edilmilan/ge360"
HUB="$ROOT/feature/centrocantiere/src/main/java/it/edilmilan/ge360/centrocantiere/JobsiteHubActivity.kt"

for f in "$HUB" "$APP/LiveJobsite.kt" "$APP/JobsiteMoneyPage.kt" "$APP/JobsitePhasesPage.kt"; do
  [ -f "$f" ] || { echo "Missing $f" >&2; exit 1; }
done

grep -Fq 'JobsiteFlow.page?.invoke' "$HUB"
grep -Fq 'JobsiteFlow.page = LiveJobsite::mount' "$APP/Ge360Application.kt"
grep -Fq 'FinanceStore(context).use { it.jobsiteSummary(id)' "$APP/LiveJobsite.kt"
grep -Fq 'Da incassare' "$APP/JobsiteMoneyPage.kt"
grep -Fq 'Incassato' "$APP/JobsiteMoneyPage.kt"
grep -Fq '"Speso"' "$APP/JobsiteMoneyPage.kt"
grep -Fq '"Margine stimato"' "$APP/JobsiteMoneyPage.kt"
grep -Fq 'Checklist e cronologia' "$APP/JobsitePhasesPage.kt"
grep -Fq 'JobsiteCenterActivity::class.java' "$APP/JobsitePhasesPage.kt"

echo "Jobsite Hub finance coverage: OK"
