import test from 'node:test'
import assert from 'node:assert/strict'
import {DOMParser, XMLSerializer} from '@xmldom/xmldom'
import JSZip from 'jszip'
import {readFile} from 'node:fs/promises'
import {openModel,address} from './model.js'

Object.assign(globalThis,{DOMParser,XMLSerializer})
const ns='http://schemas.openxmlformats.org/'
const rel=ns+'officeDocument/2006/relationships'
const bytes=zip=>zip.generateAsync({type:'uint8array'})

for (const ext of ['docx','xlsx','pptx']) {
  test('create, edit and reopen blank '+ext,async()=>{
    const template=await readFile(new URL('../app/src/main/assets/templates/blank.'+ext,import.meta.url))
    const model=await openModel(template,ext)
    const first=await model.load(0)
    if (!model.grid) assert.equal(first.items[0].value,'')
    model.edits[0].set(model.grid?'A1':0,'测试内容')
    const page=await (await openModel(await model.save(),ext)).load(0)
    assert.equal(model.grid?page.get('A1'):page.items[0].value,'测试内容')
  })
}

test('DOCX edits split runs, adds a paragraph and keeps media',async()=>{
  const zip=new JSZip()
  zip.file('word/document.xml','<w:document xmlns:w="'+ns+'wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>One</w:t></w:r><w:r><w:t>Two</w:t></w:r></w:p><w:sectPr/></w:body></w:document>')
  zip.file('word/media/sample','unchanged')
  const m=await openModel(await bytes(zip),'docx')
  assert.equal((await m.load(0)).items[0].value,'OneTwo')
  m.edits[0].set(0,'One & Two').set(1,'中文')
  const out=await m.save()
  const page=await (await openModel(out,'docx')).load(0)
  assert.deepEqual(page.items.map(x=>x.value),['One & Two','中文'])
  assert.equal(await (await JSZip.loadAsync(out)).file('word/media/sample').async('string'),'unchanged')
})

test('PPTX uses relationship id even when numeric id comes first',async()=>{
  const zip=new JSZip()
  zip.file('ppt/presentation.xml','<p:presentation xmlns:p="urn:p" xmlns:r="'+rel+'"><p:sldId id="256" r:id="r3"/></p:presentation>')
  zip.file('ppt/_rels/presentation.xml.rels','<Relationships><Relationship Id="r3" Target="slides/slide2.xml"/></Relationships>')
  zip.file('ppt/slides/slide2.xml','<a:p xmlns:a="'+ns+'drawingml/2006/main"><a:r><a:t>Title</a:t></a:r></a:p>')
  const m=await openModel(await bytes(zip),'pptx')
  m.edits[0].set(0,'标题')
  assert.equal((await (await openModel(await m.save(),'pptx')).load(0)).items[0].value,'标题')
})

test('XLSX isolates shared strings and adds formulas and literal text',async()=>{
  const zip=new JSZip()
  zip.file('xl/workbook.xml','<workbook xmlns:r="'+rel+'"><sheet name="test" r:id="r1"/></workbook>')
  zip.file('xl/_rels/workbook.xml.rels','<Relationships><Relationship Id="r1" Target="/xl/worksheets/sheet1.xml"/></Relationships>')
  zip.file('xl/sharedStrings.xml','<sst><si><t>old</t></si></sst>')
  zip.file('xl/worksheets/sheet1.xml','<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>0</v></c></row></sheetData></worksheet>')
  const m=await openModel(await bytes(zip),'xlsx')
  m.edits[0].set('A1','42').set('D2','=A1*2').set('C2',"'001")
  const page=await (await openModel(await m.save(),'xlsx')).load(0)
  assert.deepEqual(page.refs.map(page.get),['42','old','001','=A1*2'])
  assert.throws(()=>address('XFE1'))
})
