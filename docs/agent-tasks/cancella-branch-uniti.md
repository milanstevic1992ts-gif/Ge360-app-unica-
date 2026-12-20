# Compito per un agente: cancellare i branch già uniti in main

Repo: `milanstevic1992ts-gif/Ge360-app-unica-` · branch principale: `main`
Elenco di partenza: `docs/agent-tasks/branch-da-cancellare.txt` (88 branch, preparato il 18/12/2026).

Serve un `gh` autenticato con permesso di scrittura sulla repo (`gh auth status` deve mostrare lo scope `repo`).
Questo compito **non** lancia build: cancellare branch non fa partire GitHub Actions.

## Regole (non saltarle)

1. Cancella un branch **solo se** il confronto con `main` dice `ahead_by = 0`: tutto il suo lavoro è già in main.
   L'elenco è una proposta, non un ordine: il controllo si rifà al momento.
2. **Mai** cancellare: `main`, `feat/preventivi-semplici`, `feature/step-73-final-audit`
   (è la base della pull request #84 ancora aperta: cancellarlo chiuderebbe la #84).
3. **Mai** cancellare un branch che è testa (`head`) o base (`base`) di una pull request **aperta**.
4. Prima una prova a vuoto (`DRY_RUN=1`), poi quella vera. Registra ogni riga nel file di log.
5. Se una chiamata fallisce, non riprovare in giro: scrivi l'errore nel log e passa al branch dopo.
6. Alla fine riporta: quanti cancellati, quanti saltati e perché, quanti errori.

## Script

```bash
#!/usr/bin/env bash
set -u
REPO="milanstevic1992ts-gif/Ge360-app-unica-"
LIST="docs/agent-tasks/branch-da-cancellare.txt"
LOG="cancella-branch-$(date +%Y%m%d-%H%M).log"
DRY_RUN="${DRY_RUN:-1}"
KEEP="main feat/preventivi-semplici feature/step-73-final-audit"

# head e base delle pull request aperte: da non toccare
OPEN=$(gh api --paginate "repos/$REPO/pulls?state=open&per_page=100" --jq '.[] | .head.ref, .base.ref' | sort -u)

enc() { python3 -c 'import urllib.parse,sys;print(urllib.parse.quote(sys.argv[1],safe=""))' "$1"; }

deleted=0; skipped=0; failed=0
while IFS= read -r b; do
  [ -z "$b" ] && continue
  if [[ " $KEEP " == *" $b "* ]]; then echo "SALTATO (protetto) $b" | tee -a "$LOG"; skipped=$((skipped+1)); continue; fi
  if grep -Fxq "$b" <<<"$OPEN"; then echo "SALTATO (PR aperta) $b" | tee -a "$LOG"; skipped=$((skipped+1)); continue; fi
  ahead=$(gh api "repos/$REPO/compare/main...$(enc "$b")" --jq .ahead_by 2>/dev/null || echo "?")
  if [ "$ahead" != "0" ]; then echo "SALTATO (ahead_by=$ahead) $b" | tee -a "$LOG"; skipped=$((skipped+1)); continue; fi
  if [ "$DRY_RUN" = "1" ]; then echo "DA CANCELLARE $b" | tee -a "$LOG"; continue; fi
  if gh api -X DELETE "repos/$REPO/git/refs/heads/$(enc "$b")" --silent 2>>"$LOG"; then
    echo "CANCELLATO $b" | tee -a "$LOG"; deleted=$((deleted+1))
  else
    echo "ERRORE $b" | tee -a "$LOG"; failed=$((failed+1))
  fi
done < "$LIST"
echo "Fine: cancellati $deleted · saltati $skipped · errori $failed · log $LOG" | tee -a "$LOG"
```

Uso, dalla cartella della repo:

```bash
DRY_RUN=1 bash cancella-branch.sh   # prova: elenca soltanto
DRY_RUN=0 bash cancella-branch.sh   # cancella davvero
```

## Come annullare

Un branch cancellato che apparteneva a una pull request si ripristina dalla pagina della pull request
(pulsante «Restore branch»). Per gli altri, il commit resta raggiungibile dal log: ricreare con
`git push origin <sha>:refs/heads/<nome>` usando lo sha scritto nel log di GitHub o nella PR chiusa.
