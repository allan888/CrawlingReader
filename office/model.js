import JSZip from 'jszip'
const all = (node,tag) => Array.from(node.getElementsByTagNameNS('*',tag))
const first = (node,tag) => all(node,tag)[0]
const direct = (node,tag) => Array.from(node.childNodes).filter(c=>c.localName===tag)
const child = (parent,tag) => parent.ownerDocument.createElementNS(parent.namespaceURI,
  parent.prefix ? parent.prefix+':'+tag : tag)
const attr = (node,key) => Array.from(node.attributes).find(a=>a.localName===key)?.value
const xml = d => new XMLSerializer().serializeToString(d)
const richText = node => all(node,'t').map(t=>t.textContent).join('')
const spaces = t => t.setAttributeNS('http://www.w3.org/XML/1998/namespace','xml:space','preserve')

async function part(zip,path) {
  const entry = zip.file(path)
  if (!entry) throw Error('文档结构不完整')
  const raw = await entry.async('string')
  if (raw.length>12*1024*1024 || /<!DOCTYPE/i.test(raw)) throw Error('文档结构超出编辑范围')
  const d = new DOMParser().parseFromString(raw,'application/xml')
  if (first(d,'parsererror')) throw Error('文档 XML 无效')
  return d
}

async function parts(zip,base,filename,tag) {
  const d = await part(zip,base+filename)
  const rels = await part(zip,base+'_rels/'+filename+'.rels')
  const targets = new Map(all(rels,'Relationship').map(r=>[r.getAttribute('Id'),r.getAttribute('Target')]))
  return all(d,tag).map((n,i)=>{
    // A slide has both an ordinary numeric id and a relationship r:id.
    const rel=Array.from(n.attributes).find(a=>a.localName==='id' && a.namespaceURI?.endsWith('/relationships'))
    const target = targets.get(rel?.value)
    if (!target) throw Error('无法定位工作表或幻灯片')
    const url = new URL(target,'https://office.invalid/'+base)
    if (url.host !== 'office.invalid' || !url.pathname.startsWith('/'+base)) throw Error('不支持外部文档')
    return {path:decodeURIComponent(url.pathname.slice(1)),name:n.getAttribute('name') || '幻灯片 '+(i+1)}
  })
}

// Keep unchanged rich text runs, including their styling, on both sides of an edit.
function changeRuns(nodes,value) {
  const old = nodes.map(t=>t.textContent).join('')
  if (value === old) return
  let start=0, end=0
  while(start<Math.min(value.length,old.length) && value[start]===old[start]) start++
  while(end<Math.min(value.length,old.length)-start && value[value.length-1-end]===old[old.length-1-end]) end++
  let offset=0, inserted=false
  for (const t of nodes) {
    const s=t.textContent, limit=offset+s.length
    let out = s.slice(0,Math.max(0,start-offset))
    if (!inserted && start<=limit) {
      out+=value.slice(start,value.length-end)
      inserted=true
    }
    out+=s.slice(Math.max(0,old.length-end-offset))
    if (out!==s) {t.textContent=out; spaces(t)}
    offset=limit
  }
}

// Office renders explicit break elements, not literal LF in a text run.
function expandBreaks(doc,word) {
  for (const t of all(doc,'t')) {
    const run=t.parentNode
    if (run.localName!=='r' || !t.textContent.includes('\n')) continue
    const [head,...lines]=t.textContent.split('\n')
    t.textContent=head
    const parent=word?run:run.parentNode
    const before=(word?t:run).nextSibling
    for (const line of lines) {
      parent.insertBefore(child(run,'br'),before)
      const next=t.cloneNode(false)
      next.textContent=line
      if (word) parent.insertBefore(next,before)
      else {
        const r=run.cloneNode(false)
        const props=direct(run,'rPr')[0]
        if (props) r.appendChild(props.cloneNode(true))
        r.appendChild(next)
        parent.insertBefore(r,before)
      }
    }
  }
}

function paragraphs(doc,word) {
  const items=[]
  for (const p of all(doc,'p')) {
    const ns=p.namespaceURI || ''
    if (!(word ? /\/wordprocessingml\/(2006\/)?main$/ : /\/drawingml\/(2006\/)?main$/).test(ns)) continue
    // Explicit tabs, breaks, links and embedded objects separate editable text runs.
    let group=[]
    function flush() {
      if (!group.length) return
      const nodes=group
      items.push({value:nodes.map(t=>t.textContent).join(''),write:v=>changeRuns(nodes,v)})
      group=[]
    }
    for (const n of Array.from(p.childNodes)) {
      if (n.localName==='r') {
        for (const token of Array.from(n.childNodes)) {
          if (token.localName==='t') group.push(token)
          else if (token.nodeType===1 && token.localName!=='rPr') flush()
        }
      } else if (n.nodeType===1) {
        flush()
        if (n.localName==='hyperlink') {group=all(n,'t');flush()}
      }
    }
    flush()
    if (word && !first(p,'t') && !first(p,'drawing') && !first(p,'fldChar') && !first(p,'instrText')) {
      items.push({value:'',write:v=>{
        const r=child(p,'r'),t=child(p,'t')
        spaces(t);t.textContent=v;r.appendChild(t);p.appendChild(r)
      }})
    }
  }
  return items
}

export function address(ref) {
  const m=/^([A-Z]{1,3})([1-9][0-9]{0,6})$/.exec(ref)
  if (!m) throw Error('请输入单元格地址，例如 B3')
  let col=0
  for (const c of m[1]) col=col*26+c.charCodeAt(0)-64
  if (col>16384 || Number(m[2])>1048576) throw Error('超出工作表范围')
  return {col,row:Number(m[2])}
}

function worksheet(doc,strings) {
  const data=first(doc,'sheetData')
  if (!data || first(doc,'sheetProtection')) throw Error('该工作表受保护或不支持编辑')
  const cells=new Map(),rows=new Map()
  for (const row of direct(data,'row')) {
    rows.set(Number(row.getAttribute('r')),row)
    for (const c of direct(row,'c')) cells.set(c.getAttribute('r'),c)
  }
  function get(ref) {
    const c=cells.get(ref)
    if (!c) return ''
    const f=first(c,'f')
    if (f && f.textContent) return '='+f.textContent
    const v=first(c,'v')?.textContent || ''
    switch (c.getAttribute('t')) {
      case 's': return strings[Number(v)] ?? ''
      case 'inlineStr': return richText(c)
      case 'b': return v==='1'?'TRUE':'FALSE'
      default: return v
    }
  }
  function set(ref,value) {
    const {row,col}=address(ref)
    let r=rows.get(row)
    if (!r) {
      r=child(data,'row');r.setAttribute('r',String(row))
      data.insertBefore(r,direct(data,'row').find(x=>Number(x.getAttribute('r'))>row)||null)
      rows.set(row,r)
    }
    let c=cells.get(ref)
    if (!c) {
      c=child(r,'c');c.setAttribute('r',ref)
      r.insertBefore(c,direct(r,'c').find(x=>address(x.getAttribute('r')).col>col)||first(r,'extLst')||null)
      cells.set(ref,c)
      const dim=first(doc,'dimension')
      if (dim) dim.parentNode.removeChild(dim)
    }
    const formula=first(c,'f')
    if (formula?.getAttribute('t') && formula.getAttribute('t')!=='normal')
      throw Error(ref+' 包含共享或数组公式，不能单独修改')
    for (const tag of ['v','f','is']) for (const n of direct(c,tag)) c.removeChild(n)
    c.removeAttribute('t')
    if (!value) return
    const insert = n=>c.insertBefore(n,direct(c,'extLst')[0]||null)
    const v=child(c,'v')
    if (value.startsWith('=') && value.length>1) {
      const f=child(c,'f');f.textContent=value.slice(1);insert(f)
    } else if (/^-?(0|[1-9]\d*)(\.\d+)?$/.test(value) && value.replace(/\D/g,'').length<=15) {
      v.textContent=value;insert(v)
    } else if (/^(TRUE|FALSE)$/.test(value)) {
      c.setAttribute('t','b');v.textContent=value==='TRUE'?'1':'0';insert(v)
    } else {
      c.setAttribute('t','inlineStr')
      const inline=child(c,'is'),t=child(c,'t')
      spaces(t);t.textContent=value.replace(/^'/,'');inline.appendChild(t);insert(inline)
    }
  }
  return {get,set,refs:[...cells.keys()].filter(k=>k && get(k)!=='')}
}

export async function openModel(buffer,format) {
  if (!format.endsWith('x')) {
    const {convert}=await import('./legacy.js')
    buffer=await convert(buffer,format)
    format+='x'
  }
  const zip=await JSZip.loadAsync(buffer)
  if (Object.keys(zip.files).some(k=>/^_xmlsignatures\//i.test(k))) throw Error('无法编辑带数字签名的文档')
  const word=format==='docx', grid=format==='xlsx'
  if (word && zip.file('word/settings.xml')) {
    const protection=first(await part(zip,'word/settings.xml'),'documentProtection')
    if (protection && ['true','1','on'].includes(attr(protection,'enforcement'))) throw Error('文档受保护')
  }
  const sections=word ? [{name:'正文与表格',path:'word/document.xml'}] : grid ?
    await parts(zip,'xl/','workbook.xml','sheet') : await parts(zip,'ppt/','presentation.xml','sldId')
  if (!sections.length) throw Error('未找到可编辑内容')
  const strings=grid && zip.file('xl/sharedStrings.xml') ? all(await part(zip,'xl/sharedStrings.xml'),'si').map(richText) : []
  const edits=sections.map(()=>new Map())
  async function load(i) {
    const doc=await part(zip,sections[i].path)
    return grid ? {doc,...worksheet(doc,strings)} : {doc,items:paragraphs(doc,word)}
  }
  async function save() {
    const output=await JSZip.loadAsync(buffer)
    for (const [i,changes] of edits.entries()) {
      if (!changes.size) continue
      const page=await load(i)
      for (const [key,value] of changes) {
        if (/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/.test(value)) throw Error('存在无效控制字符')
        if (grid) page.set(key,value)
        else if (key<page.items.length) page.items[key].write(value)
        else if(word) {
          const body=first(page.doc,'body'),p=child(body,'p'),r=child(p,'r'),t=child(r,'t')
          spaces(t);t.textContent=value;r.appendChild(t);p.appendChild(r)
          body.insertBefore(p,direct(body,'sectPr')[0]||null)
        }
      }
      if (!grid) expandBreaks(page.doc,word)
      output.file(sections[i].path,xml(page.doc))
    }
    if (grid && edits.some(m=>m.size)) {
      const book=await part(zip,'xl/workbook.xml')
      let calc=first(book,'calcPr')
      if (!calc) {
        calc=child(book.documentElement,'calcPr')
        const after=Array.from(book.documentElement.childNodes).find(n=>
          ['oleSize','customWorkbookViews','pivotCaches','smartTagPr','smartTagTypes','webPublishing','fileRecoveryPr','webPublishObjects','extLst'].includes(n.localName))
        book.documentElement.insertBefore(calc,after||null)
      }
      calc.setAttribute('fullCalcOnLoad','1');calc.setAttribute('forceFullCalc','1')
      output.file('xl/workbook.xml',xml(book))
      if (output.file('xl/calcChain.xml')) {
        output.remove('xl/calcChain.xml')
        for (const path of ['xl/_rels/workbook.xml.rels','[Content_Types].xml']) {
          const d=await part(zip,path)
          for (const n of Array.from(d.documentElement.childNodes)) if (n.nodeType===1 &&
            (n.getAttribute('Type')?.endsWith('/calcChain') || n.getAttribute('PartName')==='/xl/calcChain.xml'))
            n.parentNode.removeChild(n)
          output.file(path,xml(d))
        }
      }
    }
    return output.generateAsync({type:'uint8array',compression:'DEFLATE',compressionOptions:{level:4}})
  }
  return {sections,word,grid,edits,load,save}
}
