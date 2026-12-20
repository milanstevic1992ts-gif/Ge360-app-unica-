# File Vault in GE360

In Altro → Sistema, usa **Carica foto e documenti ora** dopo aver sincronizzato il Data Hub.
Il server Jarvis deve dichiarare `file-vault.sync-v1` in `/api/v1/capabilities`.
La sincronizzazione automatica si attiva da **Sincronizzazione automatica**.
Le preferenze esplicite esistenti vengono mantenute. Per i file automatici serve una rete non a consumo.

Un solo gestore, DataHubFileSync, serve sia il pulsante sia il lavoro periodico.
Legge i PDF negli archivi Scanner e garanzie e le immagini della Galleria tramite URI documento.
Il limite è 50 MiB per file. Il client verifica la presenza del file sul server tramite SHA-256
e controlla il digest della ricevuta dopo il caricamento. Gli originali rimangono sul telefono.

Prima dell'uso operativo verificare con dati di prova il primo invio, la ripetizione,
il recupero dopo interruzione e la corrispondenza dei file su Debian.
