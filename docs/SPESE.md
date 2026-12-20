# Spese: cosa entra e da dove

| Origine | Come entra | Ambito |
|---|---|---|
| Spesa scritta a mano | + Aziendale oppure + Personale | scelto dall'operatore |
| Scontrino, ricevuta | da solo quando si archivia la scansione con l'importo | Aziendale |
| DDT, FIR | appena hanno un importo; senza importo restano da completare | Aziendale |
| Fattura mensile con DDT | non entra: verifica i DDT | - |
| Fattura senza DDT | da sola se "Già pagata"; altrimenti resta tra i documenti da completare | Aziendale |
| Collaboratori | da Collaboratori (vedi COLLABORATORI.md) | Aziendale |

## DDT ogni giorno, fattura a fine mese
La spesa nasce dal DDT, con la sua data e il suo cantiere. La fattura che lo comprende **non crea spese**: controlla.

1. Confronta i numeri: DDT citati in fattura e non trovati, DDT archiviati e non citati.
2. Confronta gli importi, IVA compresa. Tolleranza: un centesimo per DDT, almeno 5.
3. Se non quadra cerca il motivo: IVA dimenticata, un DDT senza importo, un DDT mancante, prezzi diversi.
4. La correzione cambia gli importi dei DDT già in Spese (`InvoiceSquare.correction`), non aggiunge una spesa.
5. Solo per DDT persi si può registrare una differenza, una volta per fattura (`ReceiptExpenseIdentity.forInvoiceDifference`).

- Se numeri e importi coincidono già alla scansione, la quadratura si conferma da sola.
- I prezzi per DDT letti dalla fattura valgono solo se la loro somma è esattamente l'imponibile.
- "Pagata" su una fattura quadrata cambia solo il suo stato (`INVOICE_PAID`).
- Se dopo la conferma cambia la spesa di un DDT, la fattura torna "Non quadra".
- Una fattura può comprendere DDT di più cantieri, fino a 100.
- Una fattura senza DDT (per esempio un noleggio) resta una spesa propria, con acconti e saldo.

## Fornitore, numero e data
Servono a collegare DDT e fattura, quindi sono obbligatori nelle nuove scansioni. "Edilcasa" ed "Edilcasa S.r.l."
sono lo stesso fornitore (`SupplierIntelligence.coreName`); se le partite IVA ci sono e sono diverse, no.
Nomi letti in modo diverso si uniscono da "Cerca DDT con un altro nome".

## Niente conteggi doppi
- Fattura e suoi DDT entrambi in Spese: segnalato come "Contata due volte"; la quadratura toglie la spesa della fattura.
- Note di credito, fascicoli misti, documenti doppi e fatture con importo da pagare diverso dal totale non si registrano da soli.
- I documenti archiviati prima di questa versione non vengono contati: si vedono solo con "Mostra anche i documenti vecchi".
- "Nessun costo" salva sul documento lo stato `NO_EXPENSE`.

## Regole da non cambiare
- Importi: `MoneyInput` (core/common). "1.200" vale milleduecento, un importo dubbio si rifiuta.
- Identificativi delle spese da documento: `ReceiptExpenseIdentity.forDocument`.
- Una spesa eliminata per errore può essere registrata di nuovo con lo stesso identificativo; un backup non la ricrea.
- Firefly: vedi FIREFLY_SYNC.md. Se è spento o non raggiungibile il movimento resta in attesa e si può modificare.

## Andamento e proiezioni
In Spese c'è il grafico del mese; "Andamento e proiezioni" apre i grafici completi (`ExpenseInsightsActivity`). Sola lettura.

- Calcoli in `ExpenseForecast`, disegno in `ExpenseCharts` (Canvas, nessuna libreria).
- **Fine mese** = speso finora + valore di mezzo di quanto si è speso negli stessi giorni rimanenti degli ultimi mesi completi (da 2 a 6). I movimenti già segnati con data futura sono il minimo.
- Senza due mesi completi, dopo il giorno 7, si usa il ritmo del mese e si scrive "stima grezza". Prima, nessuna stima.
- **Prossimi 3 mesi e fine anno**: livello di mezzo degli ultimi mesi, da almeno 3 completi.
- **Proiezioni future** (3, 6, 12 mesi): somma da oggi in avanti, resto del mese più un mese normale per volta; le spese già segnate per quel mese sono il minimo. Minimo e massimo sommano mesi tutti leggeri o tutti pesanti: è il caso limite. Le entrate compaiono solo se segnate in più di metà dei mesi usati.
- Il mese in cui si è iniziato a usare il registro (dopo il giorno 3) e i mesi senza movimenti non fanno media.
- L'intervallo è quanto è successo davvero; con 5 o 6 mesi si toglie il caso più strano per parte.
- Le stime non conoscono lavori futuri, ferie e spese non segnate: la schermata lo dice.
- Dentro un cantiere non c'è stima: un "mese normale" non esiste.
