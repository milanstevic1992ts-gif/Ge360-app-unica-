# Canale a due vie app ↔ server GE360 (IA locali)

Server: lo stesso di Jarvis (`SecureBridgeSettings`, servizio JARVIS, via Tailscale, HTTPS + token Bearer).
L'app lavora sempre in locale: senza rete i dati restano in coda e la dashboard usa l'ultima copia.

## 1. App → server: `POST /api/v1/field/events`

Header `Idempotency-Key`: lo stesso invio ripetuto non va contato due volte.

```json
{
  "schema": "ge360.field-events.v1",
  "consumption": [
    {"id": "uuid", "jobsiteId": "cantu", "workCode": "POSA-PIASTRELLE", "workName": "Posa piastrelle",
     "quantity": 12.0, "unit": "m²", "products": [{"product": "Collante", "quantity": 66.0, "unit": "kg"}],
     "recordedAt": 1797600000000}
  ],
  "feedback": [{"insightId": "ins-1", "outcome": "done", "at": 1797600000000}]
}
```

Risposta: `{"accepted": ["uuid", "ins-1"]}`. Solo gli id accettati escono dalla coda dell'app.
`outcome` vale `done` (fatto) o `dismissed` (non serve): è il segnale con cui le IA imparano.

## 2. Server → app: `GET /api/v1/field/insights?since=<epoch ms>`

```json
[
  {"id": "ins-1", "kind": "materiali", "title": "Domani in via Cantu servono 4 sacchi di collante",
   "detail": "Ne hai 3 in magazzino: comprane 1.", "jobsiteId": "cantu",
   "priority": 2, "createdAt": 1797600000000, "expiresAt": 1797686400000}
]
```

- `priority`: 1 urgente, 2 oggi, 3 da sapere. La dashboard ne mostra al massimo 5.
- `expiresAt` 0 = non scade.
- Testi brevi: titolo ≤ 140 caratteri, dettaglio ≤ 600.

## Regola per le IA locali

Il calcolo pesante lo fa il server una volta (medie, rese, prezzi). Alle IA arrivano solo
riepiloghi piccoli e già pronti da ricordare; scrivono consigli brevi nella tabella degli insight.
