import {openModel,address} from './model.js'
import './edit.css'

function node(tag,parent,text) {
  const el=document.createElement(tag)
  if (text!=null) el.textContent=text
  parent.append(el)
  return el
}

export async function edit(buffer,format,theme) {
  const model=await openModel(buffer,format)
  const root=document.querySelector('#viewer')
  root.className='editing '+theme
  const toolbar=node('nav',root)
  const prev=node('button',toolbar,'‹')
  const choose=node('select',toolbar)
  for(const [i,s] of model.sections.entries()) node('option',choose,s.name).value=i
  const next=node('button',toolbar,'›')
  const count=node('span',toolbar)
  const list=node('main',root)
  const footer=node('footer',root)
  const up=node('button',footer,'上一组')
  const indicator=node('span',footer)
  const down=node('button',footer,'下一组')
  const action=node('button',footer,model.word?'添加段落':'定位单元格')
  action.hidden=!model.grid&&!model.word
  const chunk=40
  let current=0, start=0, page, keys=[], ticket=0, data, exporting=false
  const changes=()=>model.edits[current]
  function refresh() {
    const total=model.edits.reduce((n,m)=>n+m.size,0)
    count.textContent=total?'已改 '+total+' 项':'未修改'
    window.crDirty=total>0
  }
  function draw(focus) {
    list.replaceChildren()
    list.scrollTop=0
    if (model.grid) node('small',list,"输入 = 开头的公式，或用英文单引号开头强制保存为文本。公式请在表格软件中重算。")
    if (!keys.length) node('p',list,model.grid?'可按地址添加单元格':'此页没有可编辑文字')
    for (let i=start; i<Math.min(keys.length,start+chunk); i++) {
      const key=keys[i]
      const old=model.grid?page.get(key):(page.items[key]?.value??'')
      const line=node('label',list)
      const caption=node('span',line,model.grid?key:(model.word?'段落 ':'文字 ')+(i+1))
      const field=node('textarea',line)
      field.rows=1
      field.spellcheck=false
      field.placeholder=model.grid?'空单元格':'输入文字'
      field.value=changes().get(key)??old
      field.maxLength=model.grid?32767:250000
      function resize() {
        field.style.height='auto'
        field.style.height=Math.min(380,field.scrollHeight+3)+'px'
        caption.classList.toggle('changed',changes().has(key))
      }
      field.oninput=()=>{
        if (field.value===old) changes().delete(key)
        else changes().set(key,field.value)
        resize()
        refresh()
      }
      resize()
      if (key===focus) {field.focus();field.scrollIntoView({block:'center'})}
    }
    up.disabled=start===0
    down.disabled=start+chunk>=keys.length
    indicator.textContent=keys.length?(start+1)+'–'+Math.min(keys.length,start+chunk)+' / '+keys.length:'0'
    refresh()
  }
  async function select(i) {
    const token=++ticket
    current=i
    choose.value=i
    prev.disabled=i===0
    next.disabled=i===model.sections.length-1
    list.replaceChildren()
    footer.hidden=true
    try {
      const found=await model.load(i)
      if (ticket!==token) return
      page=found
      keys=model.grid?[...page.refs]:page.items.map((_,i)=>i)
      if (model.grid && !keys.length) keys.push('A1')
      for (const k of changes().keys()) if (!keys.includes(k)) keys.push(k)
      start=0
      footer.hidden=false
      draw()
    } catch(e) {node('p',list,e.message||'此页无法编辑')}
  }
  choose.onchange=()=>select(Number(choose.value))
  prev.onclick=()=>select(current-1)
  next.onclick=()=>select(current+1)
  up.onclick=()=>{start-=chunk;draw()}
  down.onclick=()=>{start+=chunk;draw()}
  function locate(key) {
    if(!keys.includes(key)) keys.push(key)
    start=Math.floor(keys.indexOf(key)/chunk)*chunk
    draw(key)
  }
  action.onclick=()=>{
    if(model.word) return locate(keys.length)
    const dialog=node('dialog',root)
    const form=node('form',dialog)
    const input=node('input',form)
    input.placeholder='单元格地址，例如 B3'
    const ok=node('button',form,'定位')
    const cancel=node('button',form,'取消')
    cancel.type='button'
    cancel.onclick=()=>dialog.close()
    dialog.onclose=()=>dialog.remove()
    const error=node('p',form)
    form.onsubmit=e=>{
      e.preventDefault()
      const ref=input.value.trim().toUpperCase()
      try {address(ref)} catch(err) {error.textContent=err.message;return}
      dialog.close()
      locate(ref)
    }
    dialog.showModal()
  }
  await select(0)
  window.crStatus='ready'
  window.crStart=()=>{
    if (exporting) return
    exporting=true
    root.inert=true
    data=null
    window.crStatus='working'
    model.save().then(bytes=>{
      if(bytes.length>48*1024*1024) throw Error('保存结果超过 48 MiB')
      data=bytes
      window.crStatus='ok:'+bytes.length
    }).catch(err=>{
      window.crStatus='error:'+String(err.message).slice(0,140)
    })
  }
  window.crResume=()=>{data=null;exporting=false;root.inert=false;window.crStatus='ready'}
  window.crChunk=offset=>{
    let binary=''
    const end=Math.min(data.length,offset+196608)
    for(let i=offset;i<end;i+=16384) binary+=String.fromCharCode(...data.subarray(i,Math.min(i+16384,end)))
    return btoa(binary)
  }
}
