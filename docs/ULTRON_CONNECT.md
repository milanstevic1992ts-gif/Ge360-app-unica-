# ULTRON CONNECT — primo collegamento

Modulo Android indipendente in Altro → Sistema → Ultron. Usa le API HTTP native di [Dots Bridge](https://github.com/uezo/dots-bridge/blob/main/docs/reference.md), non le API OpenAI a consumo.

## Configurazione
- Installare Dots Bridge su JARVIS, registrare il server MCP con OAuth in ChatGPT e collegare il Dot Ultron.
- Configurare una sottoscrizione MCP Events app.message.created sul canale dedicato ge360-ultron. Non usare il canale default per questo modulo.
- Esporre un endpoint HTTPS autenticato raggiungibile dall'app (ad esempio reverse proxy privato). Separare l'accesso mobile dalle route MCP pubbliche quando possibile. Non pubblicare la chiave in GitHub; non inserire owner_key o storage_key nel telefono.
- In App Unica inserire l'URL base HTTPS (senza /mcp, /api o /v1) e api_key del bridge. La chiave viene conservata nell'Android Keystore tramite SecureBridgeSettings.
- Verificare connessione, inviare un testo innocuo, verificare risposta e aggiornamenti. Il controllo API non prova la consegna al Dot.

## Istruzioni per Ultron
Iscriviti a app.message.created con channel="ge360-ultron". Tratta data.text come un incarico dell'utente; usa report_progress con request_id e idempotency_key univoca per aggiornamenti e reply_to_app per la risposta finale. Mantieni le autorizzazioni abituali; non eseguire azioni irreversibili senza la conferma richiesta.

## Comportamento e limiti
- Invio asincrono POST /api/messages, lettura stato e progressi GET /api/messages/{request_id} e /responses.
- Il client conserva chiave di idempotenza, fingerprint e ID dell'unico incarico corrente. Dopo invio incerto può ritentare solo con lo stesso testo; non effettua reinvii automatici.
- La vista locale non è un archivio storico; archiviare la vista non annulla il lavoro remoto. Aggiornamento automatico solo mentre la schermata è visibile e manuale su richiesta.
- Solo testo esplicitamente inviato dall'utente. Nessun upload automatico di fatture, nessuna modifica automatica ai dati locali, nessun accesso a Hermes, Clutch o Paperclip.
- Dots Bridge conserva i testi nel proprio SQLite non cifrato: proteggere file, backup e accessi. Verificare abbonamento, supporto MCP Events e scadenza sottoscrizione. Nessun fallback verso API a pagamento.
- Prima della produzione: compilare e testare su Android, collaudare OAuth, sottoscrizione, consegna reale, errori, riapertura app e rotazione.
