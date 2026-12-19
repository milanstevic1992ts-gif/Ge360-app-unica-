# Spese: cosa entra e da dove

| Origine | Come entra | Ambito |
|---|---|---|
| Spesa scritta a mano | + Aziendale oppure + Personale | scelto dall'operatore |
| Scontrino, ricevuta | da solo quando si archivia la scansione con l'importo | Aziendale |
| Fattura | da sola se "Già pagata"; altrimenti resta tra i documenti da completare. Acconti e saldo si registrano dalla fattura | Aziendale |
| DDT, FIR | appena hanno un importo; senza importo restano da completare | Aziendale |
| Collaboratori | da Collaboratori (vedi COLLABORATORI.md) | Aziendale |

## Niente conteggi doppi
- Un DDT compreso in una fattura (collegato a mano o citato nel testo della fattura) non genera una spesa.
- Se il DDT era già in Spese e arriva la fattura dello stesso fornitore entro 60 giorni, l'app chiede prima e può togliere i DDT.
- Note di credito, fascicoli misti, documenti doppi e fatture con importo da pagare diverso dal totale non si registrano da soli.
- I documenti archiviati prima di questa versione non vengono contati: si vedono solo con "Mostra anche i documenti vecchi".
- "Nessun costo" salva sul documento lo stato `NO_EXPENSE`.

## Regole da non cambiare
- Importi: `MoneyInput` (core/common). "1.200" vale milleduecento, un importo dubbio si rifiuta.
- Identificativi delle spese da documento: `ReceiptExpenseIdentity.forDocument`.
- Una spesa eliminata per errore può essere registrata di nuovo con lo stesso identificativo; un backup non la ricrea.
- Firefly: vedi FIREFLY_SYNC.md. Se è spento o non raggiungibile il movimento resta in attesa e si può modificare.
