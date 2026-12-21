// Activity | Titolo | Sintesi | Riga o campo | Riga o campo | Azione principale
const catalog = `
Main|Oggi|Venerdì 18 dicembre|Riepilogo · 3 cantieri|Ore e timer|Rapportino
AltroFragment|Altro|Strumenti di lavoro|Clienti • Rapportino|Scanner • Spese • Garanzie|Cerca
ContiFragment|Conti|Incassato nel 2026|Da incassare|Margine medio|Andamento
Clients|Centro clienti|12 clienti|Cerca per nome|Ultimo contatto|Nuovo cliente
Agenda|Agenda|18 dicembre|08:00 · Sopralluogo|14:00 · Consegna|Nuovo impegno
OperationalDay|Giornata operativa|3 interventi|In programma|Completati|Apri agenda
WeeklySitePlanner|Settimana|14 – 20 dicembre|Lun • Mar • Mer • Gio • Ven|Squadre assegnate|Pianifica
OperationsPlanning|Pianificazione|Prossimi lavori|In attesa|Confermati|Nuovo lavoro
CrewPlanner|Squadre|4 disponibili|Cantiere|Collaboratori|Assegna
DailyWork|Rapportino|04 h 30 min|Cantiere o intervento|Lavorazioni e ore|Salva rapportino
DailyReportEngine|Riepilogo giornaliero|18 dicembre|Ore registrate|Materiali utilizzati|Apri rapporto
Collaborators|Collaboratori|Squadra interna|Cerca collaboratore|Presenze|Aggiungi
ExternalCollaborators|Esterni|Imprese e artigiani|Nominativo|Contatti|Aggiungi
Compensation|Compensi|Dicembre|Ore lavorate|Importo|Registra
Jobsites|Cantieri|3 cantieri attivi|Via Roma · Bagno|Via Carducci · Pitture|Nuovo cantiere
JobsiteCenter|Centro cantiere|Via Roma|Stato lavori|Costi e ore|Apri attività
JobsiteHub|Cantiere|Ristrutturazione bagno|Cliente|Documenti|Apri cantiere
JobsiteLabor|Manodopera|16 ore|Collaboratori|Costo orario|Registra ore
JobsiteArchive|Archivio cantieri|Lavori conclusi|Cerca indirizzo|Ultimo aggiornamento|Dettagli
JobsiteTaskPlan|Piano lavori|3 fasi|Demolizioni|Posa rivestimenti|Aggiungi fase
JobsiteTodo|Da fare|2 attività aperte|Verifica misure|Ordine materiali|Nuova attività
JobsiteProgress|Avanzamento|60% completato|Lavorazioni|Note dal cantiere|Aggiorna
JobsiteCostAnalytics|Costi cantiere|Via Roma|Materiali|Manodopera|Dettagli
Logistics|Logistica|Prossima consegna|Destinazione|Materiali e mezzi|Apri lista
WorkPreparation|Preparazione|Inizio lunedì|Da comprare|Da portare|Aggiungi voce
VanMode|Furgone|Carico di oggi|Attrezzatura|Materiali|Verifica carico
Tomorrow|Domani|2 cantieri|Prima partenza|Da preparare|Apri lista
WorkChecklist|Lista lavori|4 di 6 completati|Protezione superfici|Pulizia finale|Aggiungi
Gallery|Galleria|Foto del cantiere|Prima dei lavori|Avanzamento|Aggiungi foto
FloorPlans|Rilievi|2 rilievi salvati|Appartamento · 63 m²|Bagno · 6 m²|Nuovo rilievo
FloorPlanEditor|Pianta 2D|Appartamento · 63 m²|Pianta 2D|Vista 3D|Aggiungi stanza
FloorPlanEditor.3D|Vista 3D|Appartamento · 63 m²|Pianta 2D|Vista 3D|Seleziona stanza
DrawRoom|Disegna stanza|Bagno|Lunghezza|Larghezza|Salva stanza
FloorPlanWallEditor|Parete|Parete A|Lunghezza|Altezza|Salva parete
FloorPlanOpeningEditor|Apertura|Porta o finestra|Larghezza|Altezza|Salva apertura
SurveySurfacePicker|Superfici|Bagno|Pareti nette|Pavimento e soffitto|Usa nel preventivo
Estimates|Preventivi|3 in attesa|Cerca cliente|Ultimi preventivi|Nuovo preventivo
SimpleEstimate|Nuovo preventivo|Dati del lavoro|Cliente|Rilievo e lavorazioni|Salva bozza
Expenses|Spese|Dicembre|Categoria|Ultime registrazioni|Registra spesa
ExpenseInsights|Andamento|Proiezioni future|3 mesi • 6 mesi • 12 mesi|Dettaglio mensile|Apri mese
Fiscal|Fisco|Anno corrente|Scadenze|Riepilogo|Dettagli
Scanner|Scanner|Documenti|Scontrino o fattura|Documento di trasporto|Scansiona
DocumentExpenses|Spese documentate|Documenti acquisiti|Fornitore|Totale|Apri documento
InvoiceSquare|Fatture|Da controllare|Ricevute|Da collegare|Apri fattura
DeliveryMonth|DDT del mese|Dicembre|Fornitore|Documenti|Apri elenco
InvoiceReview|Verifica fattura|Documento acquisito|Numero e data|Imponibile e IVA|Conferma
DocumentReconciliation|Riconciliazione|Abbinamenti|Fattura|DDT collegati|Conferma
SupplierDirectory|Fornitori|Rubrica|Cerca fornitore|Recapiti|Nuovo fornitore
Fir|Formulari rifiuti|Archivio FIR|Data trasporto|Cantiere|Nuovo formulario
ToolWarranty|Garanzie|Attive e scadute|Prodotto e scontrino|1 • 2 • 3 • 5 anni|Nuova garanzia
ToolsHub|Strumenti|Attrezzatura|Inventario|Garanzie|Apri strumenti
Tools|Attrezzi|Inventario|Cerca attrezzo|Assegnazione|Nuovo attrezzo
MaterialCalculator|Calcolo materiali|Quantità necessaria|Superficie|Resa e sfrido|Calcola
Materials|Materiali|Catalogo|Cerca materiale|Prezzo unitario|Aggiungi materiale
DdtReview|Verifica DDT|Bolla acquisita|Fornitore e data|Righe materiali|Conferma
MaterialEvidenceActivityV13|Storico materiali|Prezzi rilevati|Materiale|Documenti collegati|Apri storico
Marketing|Marketing|Contenuti|Campagne|Risultati|Dettagli
Messages|Messaggi|Conversazioni|Da leggere|Recenti|Apri messaggio
Backup|Backup|Dati locali|Ultimo salvataggio|Ripristino|Crea backup
Jarvis|Jarvis|Assistente|Richieste|Suggerimenti|Apri
JarvisDocument|Documento|Analisi|Dati estratti|Verifiche|Apri originale
ProactiveAlerts|Avvisi|Da verificare|Scadenze|Priorità|Dettagli
JarvisOperations|Operazioni|Attività recenti|In attesa|Completate|Dettagli
AgentInbox|Posta agenti|Nuove proposte|Da valutare|Archivio|Apri proposta
UltronConnect|Ultron|Connessione|Indirizzo server|Stato|Verifica
Diagnostics|Diagnostica|Stato applicazione|Versione|Controlli|Apri dettagli
`.trim().split('\n').map(line => line.split('|'))

const green='143F35', ink='182F29', paper='F6F6F2', white='FFFFFF', mint='DCEEE6', ochre='A55E00', muted='52665F'
const paint = hex => [{type:'SOLID',color:figma.util.rgb('#'+hex)}]
function box(parent,name,x,y,w,h,bg,r=0) {
  const b=figma.createFrame()
  parent.appendChild(b)
  b.name=name
  b.resize(w,h)
  b.x=x
  b.y=y
  b.fills=paint(bg)
  b.cornerRadius=r
  return b
}
function label(parent,name,x,y,w,value,size,color=ink,bold=false,align='LEFT') {
  const t=figma.createText()
  parent.appendChild(t)
  t.name=name
  t.fontName={family:'Inter',style:bold?'Bold':'Regular'}
  t.fontSize=size
  t.fills=paint(color)
  t.characters=value
  t.resize(w,Math.ceil(size*1.3))
  t.textAutoResize='HEIGHT'
  t.textAlignHorizontal=align
  t.x=x
  t.y=y
  return t
}
function button(parent,x,y,w,value,active=true) {
  const b=box(parent,value,x,y,w,52,active?ochre:white,15)
  label(b,'Etichetta',8,16,w-16,value,15,active?white:green,true,'CENTER')
}
function vector(parent,x,y,w,h,body) {
  const v=figma.createNodeFromSvg('<svg xmlns="http://www.w3.org/2000/svg" width="'+w+'" height="'+h+'" viewBox="0 0 '+w+' '+h+'">'+body+'</svg>')
  parent.appendChild(v)
  v.x=x
  v.y=y
  v.name='Disegno modificabile'
}
function plan(parent,iso) {
  const b=box(parent,'Rilievo dimostrativo',20,354,350,298,mint,16)
  let svg=''
  for(let i=0;i<350;i+=16) svg+='<path d="M'+i+' 0v298" stroke="#C6E2D6"/>'
  for(let i=0;i<298;i+=16) svg+='<path d="M0 '+i+'h350" stroke="#C6E2D6"/>'
  const rooms=[[0,0,145,86],[145,0,95,86],[0,86,94,84],[94,86,146,84]]
  function point(x,y,z) {
    return iso?[144+(x-y)*0.74,86+(x+y)*0.40-z]:[55+x,64+y]
  }
  function poly(points,c) {
    svg+='<polygon stroke="#143F35" stroke-width="2" fill="#'+c+'" points="'+points.map(p=>p.join(',')).join(' ')+'"/>'
  }
  rooms.forEach(([x,y,w,h],i)=>{
    const a=point(x,y,0),b=point(x+w,y,0),c=point(x+w,y+h,0),d=point(x,y+h,0)
    poly([a,b,c,d],i===1?'FBE1B7':white)
    if(iso) {
      poly([a,b,point(x+w,y,42),point(x,y,42)],'AED5C5')
      poly([a,d,point(x,y+h,42),point(x,y,42)],'82B59F')
    }
  })
  vector(b,0,0,350,298,svg)
  if(!iso) rooms.forEach(([x,y,w,h],i)=>label(b,'Ambiente',55+x,64+y+h/2-8,w,['Soggiorno','Bagno','Cucina','Camera'][i],12,green,true,'CENTER'))
}
const nav=['Main','Jobsites','Estimates','FloorPlans','AltroFragment']
function draw(page,row,index) {
  const [id,title,summary,first,second,cta]=row
  const screen=box(page,id+' · '+title,(index%8)*454,Math.floor(index/8)*916,390,844,paper)
  const root=nav.includes(id)
  if(!root) {
    const back=box(screen,'Indietro',20,24,48,48,white,14)
    vector(back,12,12,24,24,'<path d="M20 12H4 M12 4L4 12L12 20" fill="none" stroke="#143F35" stroke-width="2"/>')
  }
  label(screen,'Marchio',root?20:80,37,105,'GE360',17,green,true)
  if(id==='Main') button(screen,270,22,100,'Cerca',false)
  else label(screen,'Firma',196,42,174,'EDIL MILAN STEVIC',11,ochre,true,'RIGHT')
  label(screen,'Titolo',20,91,350,title,27,ink,true)
  const hero=box(screen,'Riepilogo',20,168,350,108,green,18)
  label(hero,'Sezione',18,18,314,'RIEPILOGO',11,mint,true)
  label(hero,'Dato principale',18,44,314,summary,21,white,true)
  if(id==='Main') {
    hero.y=146
    hero.resize(350,133)
    hero.children[0].visible=false
    hero.children[1].y=19
    button(hero,16,64,154,'Riepilogo',false)
    button(hero,180,64,154,'Rapportino')
    label(screen,'Sezione',20,306,350,'AZIONI RAPIDE',12,ochre,true)
    button(screen,20,334,170,'Rilievi',false)
    button(screen,200,334,170,'Spese',false)
    const agenda=box(screen,'Agenda',20,410,350,137,white,18)
    label(agenda,'Sezione',18,18,314,'AGENDA E ALTRE SCADENZE',11,ochre,true)
    label(agenda,'Evento',18,47,314,'08:00   Sopralluogo',19,ink,true)
    label(agenda,'Indirizzo',18,82,314,'Via Roma · Ristrutturazione bagno',14,muted)
    const work=box(screen,'Cantiere',20,563,350,163,mint,18)
    label(work,'Sezione',18,18,314,'LAVORO IN CORSO',11,green,true)
    label(work,'Lavoro',18,43,314,'Via Carducci · Pitture',19,green,true)
    button(work,18,90,314,'Ore e timer')
  } else if(id.startsWith('FloorPlanEditor')) {
    const iso=id.endsWith('.3D')
    button(screen,20,288,170,first,!iso)
    button(screen,200,288,170,second,iso)
    plan(screen,iso)
  } else {
    const form=['DrawRoom','FloorPlanOpeningEditor','FloorPlanWallEditor','SimpleEstimate','InvoiceReview','DdtReview','UltronConnect','MaterialCalculator','DailyWork','ToolWarranty','Compensation'].includes(id)
    label(screen,'Sezione',20,309,350,form?'DATI DA INSERIRE':'IN EVIDENZA',12,muted,true)
    ;[first,second].forEach((value,i)=>{
      const card=box(screen,value,20,340+98*i,350,84,form||i===0?white:mint,16)
      label(card,'Voce',16,form?14:30,295,value,16,green,true)
      if(form) box(card,'Linea campo',16,64,318,1,'ABBFB7')
      else vector(card,308,30,24,24,'<path d="M9 5l7 7-7 7" fill="none" stroke="#143F35" stroke-width="2"/>')
    })
    if(id==='JobsiteProgress') box(box(screen,'Avanzamento',20,558,350,12,mint,6),'60%',0,0,210,12,green,6)
    if(id==='ExpenseInsights') [36,56,48,75,84,65].forEach((v,i)=>box(screen,'Mese '+(i+1),24+i*58,640-v,44,v,i===5?ochre:green,5))
  }
  if(id!=='Main') button(screen,20,root?688:760,350,cta)
  if(root) {
    const bar=box(screen,'Navigazione',0,758,390,86,white)
    const icons=['M3 10L12 3L21 10V21H15V14H9V21H3Z','M2 18H22V21H2Z M4 18V15Q4 6 12 6T20 15V18 M12 4V13','M5 3H15L20 8V21H5Z M9 13H16 M9 17H14','M3 3H21V21H3Z M3 13H8 M12 3V16 M12 13H16','M3 3H9V9H3Z M15 3H21V9H15Z M3 15H9V21H3Z M15 15H21V21H15Z']
    nav.forEach((key,i)=>{
      const selected=id===key, color=selected?white:muted
      const item=box(bar,key,3+i*77,8,75,62,selected?green:white,14)
      vector(item,25,7,24,24,'<path d="'+icons[i]+'" stroke="#'+color+'" stroke-width="1.8" stroke-linejoin="round" fill="none"/>')
      label(item,'Destinazione',1,37,73,['Oggi','Cantieri','Preventivi','Rilievi','Altro'][i],11,color,selected,'CENTER')
    })
  }
  return screen
}
async function run() {
  for(const style of ['Regular','Bold']) await figma.loadFontAsync({family:'Inter',style})
  const page=figma.createPage()
  page.name='GE360 · Layout Android'
  await figma.setCurrentPageAsync(page)
  const frames=catalog.map((row,i)=>draw(page,row,i))
  figma.viewport.scrollAndZoomIntoView(frames.slice(0,3))
  figma.closePlugin(frames.length+' tavole create')
}
run().catch(error=>figma.closePlugin(String(error)))
