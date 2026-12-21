// node design/figma/check.cjs – verifica il catalogo senza installare Figma.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const {execFileSync} = require('node:child_process')
const vm = require('node:vm')
process.chdir(__dirname + '/../..')
const activities = new Set()
for (const path of execFileSync('git',['ls-files','*src/main/AndroidManifest.xml'],{encoding:'utf8'}).trim().split('\n')) {
  for (const match of fs.readFileSync(path,'utf8').matchAll(/<activity\s[^>]*?android:name="([^"]+)"/g)) {
    activities.add(match[1].split('.').pop().replace(/Activity$/,''))
  }
}
function node() {
  return {
    children:[],
    appendChild(n){this.children.push(n)},
    resize(w,h){assert(w>0 && h>0);this.width=w;this.height=h}
  }
}
const page=node()
const figma={
  util:{rgb:s=>{assert.match(s,/^#[0-9A-F]{6}$/);return s}},
  createPage:()=>page, setCurrentPageAsync:async()=>{}, loadFontAsync:async()=>{},
  createText:node, createFrame:node, createNodeFromSvg:svg=>({svg}),
  viewport:{scrollAndZoomIntoView(){}},
  closePlugin(message){assert.equal(message,page.children.length+' tavole create')}
}
vm.runInNewContext(fs.readFileSync('design/figma/code.js','utf8'),{figma})
setImmediate(()=>{
  const names=new Set(page.children.map(s=>s.name.split(' · ')[0]))
  assert.equal(names.size,page.children.length)
  for(const name of activities) assert(names.has(name),name)
  assert(activities.size>0)
  for(const screen of page.children) {
    assert.equal(screen.width,390)
    assert.equal(screen.height,844)
    for(const child of screen.children) assert(child.y+child.height<=844 && child.x+child.width<=390,screen.name)
  }
  console.log(activities.size+' Activity, '+names.size+' tavole')
})

// Anteprima statica per la revisione del progetto su GitHub.
function render(n) {
  if(n.visible===false) return ''
  const color=n.fills && n.fills[0].color
  let body
  if(n.svg) body=n.svg
  else if(n.characters) {
    const align=n.textAlignHorizontal
    const [anchor,x]=align==='CENTER'?['middle',n.width/2]:align==='RIGHT'?['end',n.width]:['start',0]
    const value=n.characters.replace(/&/g,'&amp;').replace(/</g,'&lt;')
    body='<text font-size="'+n.fontSize+'" font-weight="'+(n.fontName.style==='Bold'?700:400)+'" fill="'+color+'" x="'+x+'" y="'+n.fontSize+'" text-anchor="'+anchor+'">'+value+'</text>'
  } else {
    body='<rect width="'+n.width+'" height="'+n.height+'" rx="'+n.cornerRadius+'" fill="'+color+'"/>'+n.children.map(render).join('')
  }
  return '<g transform="translate('+n.x+' '+n.y+')">'+body+'</g>'
}
if(process.argv.includes('--preview')) setImmediate(()=>{
  const body=['Main','FloorPlanEditor','FloorPlanEditor.3D'].map((key,i)=>{
    const screen=page.children.find(n=>n.name.startsWith(key+' · '))
    return render({...screen,x:20+410*i,y:20,cornerRadius:24})
  }).join('')
  fs.writeFileSync('design/figma/Anteprima.svg','<svg xmlns="http://www.w3.org/2000/svg" width="1250" height="884" font-family="Inter, sans-serif"><rect width="1250" height="884" fill="#CBDAD3"/>'+body+'</svg>\n')
})
