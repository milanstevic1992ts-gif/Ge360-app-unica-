#!/usr/bin/env bash
set -euo pipefail

failed=0
helper="core/common/src/main/java/it/edilmilan/ge360/core/common/db/PreservingSQLiteOpenHelper.kt"
for contract in 'final override fun onUpgrade' 'migrate(db, oldVersion, newVersion)' 'final override fun onDowngrade' 'Migrazione GE360 non implementata: database conservato'; do
  if ! grep -Fq "$contract" "$helper"; then
    echo "Contratto helper conservativo mancante: $contract" >&2
    failed=1
  fi
done
while IFS= read -r file; do
  version=$(sed -nE 's/.*DB_VERSION[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' "$file" | tail -n1)
  [[ -z "$version" || "$version" -le 1 ]] && continue

  # Step 10 uses the final onUpgrade in the preserving helper and overrides migrate.
  if grep -Eq ':[[:space:]]*PreservingSQLiteOpenHelper\(' "$file"; then
    method=migrate
  else
    method=onUpgrade
  fi
  if ! grep -Eq "override fun ${method}[[:space:]]*\\(" "$file"; then
    echo "Migrazione mancante per DB_VERSION=$version: $file ($method)" >&2
    failed=1
    continue
  fi
  if grep -Eq "override fun ${method}\\([^)]*\\)[[:space:]]*(=[[:space:]]*Unit|\\{[[:space:]]*\\})" "$file"; then
    echo "Migrazione vuota per DB_VERSION=$version: $file" >&2
    failed=1
  fi
done < <(grep -RlE --include='*.kt' 'DB_VERSION[[:space:]]*=[[:space:]]*[0-9]+' app feature core)

# Ogni database GE360 deve usare l'helper conservativo: il gestore predefinito
# di Android cancella in silenzio un file corrotto.
while IFS= read -r file; do
  [[ "$file" == "$helper" ]] && continue
  echo "Database senza helper conservativo (usa PreservingSQLiteOpenHelper): $file" >&2
  failed=1
done < <(grep -RlE --include='*.kt' ':[[:space:]]*SQLiteOpenHelper[[:space:]]*\(' app feature core | grep -v -e '/src/test/' -e '/src/androidTest/' || true)

if [[ "$failed" -ne 0 ]]; then
  exit 1
fi

echo "Contratti di migrazione SQLite verificati."
