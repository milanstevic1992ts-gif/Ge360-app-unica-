# STEP 25 — Smart Preventivi

Base STEP 24 39a482216eabac501f2adaf34758eb90da1a8289; RC gate passed.

- Archive uses a separate typed read-only header projection, one background query per refresh, no item or cost reads in getView. Local multiword/status filtering, restored search, empty/error states. No unsaved header can be persisted through projection.
- Open editable quote directly into work editor. Protected quotes still show the existing actions and integrity controls. Overflow opens original actions; deletion remains via existing protected store policy (see archive actions). New quote prioritizes work entry with explicit save draft alternative.
- Catalog: user-controlled local favorites and recent scopes, accent-insensitive multiword search, technical descriptions and tags indexed, explicit price source. Favorite codes only, no automatic price learning or changes to saved price list.
- Quick and detailed amounts require valid explicit decimal input, no silent missing price converted to zero through the Details shortcut. Existing measured provenance guard, versioned calculations, transaction and lifecycle remain.
- No new schema, no automatic contract modifications. Favorites stored in local UI preferences (not synced). Economic details available via Economy cantiere, not repeated in archive rows.
- RC gate and unit tests required; manual review for keyboard, star vs row tap, protected quotes, long list, theme and cancellation.
