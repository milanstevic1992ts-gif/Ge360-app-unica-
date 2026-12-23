# X01 — Un solo Jarvis

Scelta di Milan: funzionale, semplice, deve facilitare la vita. Regola: una funzione che chiede un gesto in più deve toglierne almeno due.

- **Un tasto.** `TalkWidget` sulla schermata del telefono e `TalkTile` nella tendina aprono `TalkActivity` che ascolta subito.
- **Due messaggi.** `JarvisDay`, 6:45 e 18:00, solo se c'è qualcosa. Quello della sera sostituisce «Carico di domani», «Materiali della prossima fase», «Rate da chiedere» e «Chiudi la giornata»; i calcoli serali di acquisti e rate continuano a girare. Restano a parte appuntamenti, paghe e auguri, che hanno un'ora loro. Gli avvisi continui dal server sono spenti finché non si accendono da «Avvisi dal server».
- **Chi ha lavorato.** `JarvisAsk` lo chiede dopo «hai preso?», un cantiere alla volta. Si risponde a voce («io e Marco tutto il giorno, Ana mezza»), con «Come l'ultima volta» o aprendo la giornata. Scrive le stesse presenze di «Chiudi la giornata», senza toccare timer e paghe, con Annulla. Non chiude il rapportino.
- **Un nome.** In navigazione c'è solo Jarvis. Collegamento al server, avvisi, proposte degli agenti, Dots Bridge e briefing sono in Altro, «Jarvis · strumenti avanzati».
- **Oggi più corta.** Tasto, checklist, timer, cantieri di oggi, quattro gesti, da fare. Il resto è in «Mostra altro»; nessuna schermata è stata tolta.

Verificato: tipi con SDK simulato, 1089 test JVM, script di verifica, XML ben formati. Da verificare: Gradle e risorse (aapt), widget, tendina, avvisi e voce sul telefono.
