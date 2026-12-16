# DATA VAULT 02 — App Unica

Altro → Sistema → Sincronizza PDF e foto su Debian. Prima sincronizzare il Data
Hub per rendere disponibili le associazioni e i metadati. Conferma esplicita,
HTTPS obbligatorio e token Jarvis già cifrato. Il backend deve dichiarare
file-vault.sync-v1 in /api/v1/capabilities.

Scanner: PDF nelle cartelle gestite scanner o Scontrini garanzia.
Galleria: URI content di documenti SAF leggibili, immagini JPEG/PNG/WebP/HEIC/HEIF
e PDF. Nessuna ricerca indiscriminata sul dispositivo, nessun accesso Drive
separato. File massimo 50 MiB, o limite inferiore configurato lato backend.

Copia temporanea privata di un file per volta, SHA-256, confronto con hash
Galleria se disponibile, GET di verifica e PUT solo per asset non presente.
Il server verifica l'identità, i byte e la dimensione. Una ripetizione
manuale recupera gli invii non confermati senza duplicare la stessa identità.
Non è una ripresa a metà del singolo file. File mancanti, UUID legacy,
URI non leggibili o file troppo grandi sono segnalati come non disponibili/errori.
Gli originali restano intatti. Non elimina asset storici sul server.
Una terminazione improvvisa del processo può lasciare temporanei in cache.
La sincronizzazione è in primo piano su richiesta (thread di processo,
non un servizio Android persistente); non garantita dopo chiusura del processo.

Test Android e collaudo con PDF e immagini reali in un ambiente isolato necessari.
Non ancora inclusi allegati di altri moduli, OCR server, event engine o accesso
autonomo agli agenti. Non distribuire agli agenti il token generale del backend.
