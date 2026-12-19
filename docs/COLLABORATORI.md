# Collaboratori: come si paga

| Tipo | Cosa si registra | Dove finisce |
|---|---|---|
| Fisso settimanale | una paga per settimana | Spese, `weekly-pay:{persona}:{lunedi}` |
| Fisso mensile | uno o piu acconti, poi il saldo | Spese, `monthly-pay:{persona}:{aaaa-MM}:{uuid}` |
| Cottimo al m2 / A corpo | il lavoro (quanto si deve), poi i pagamenti | Compensi + Spese collegata `ge360-compensi-payment:{pagamento}` |

- Il mese e chiuso quando i pagamenti raggiungono la paga o quando si spunta "il mese e chiuso".
- La paga mensile non crea maturati in Compensi: verrebbe contata due volte. Il profilo usa `mode=PIECEWORK` solo per non cambiare il formato del backup.
- Il pagamento di un lavoro scrive Compensi e Spese con lo stesso identificativo; ripetere la conferma non lo duplica.
- Ogni pagamento finisce in Spese, anche da "Paghe e cottimi". I vecchi pagamenti rimasti fuori si recuperano con "Pagamenti non ancora in Spese"; quelli simili a un'uscita esistente restano da controllare a mano.
- Annullare un pagamento: storno in Compensi, poi rimozione dalle Spese (resta nello storico). Un lavoro annullato diventa `VOIDED`, non viene cancellato.
- Promemoria: ogni sabato e l'ultimo giorno del mese alle 19:00.
