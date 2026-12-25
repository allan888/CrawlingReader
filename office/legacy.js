// Legacy formats are converted to editable Open XML copies, never overwritten.
import JSZip from 'jszip'
import {parseMsDoc} from '@file-viewer/doc'
import {parsePpt} from '@file-viewer/ppt'
import PptxGenJS from 'pptxgenjs'
import * as excel from 'styled-exceljs'

function word(buffer) {
  const src = parseMsDoc(buffer)
  const zip = new JSZip()
  const escape = s => s.replace(/[\x00-\x08\x0b\x0c\x0e-\x1f]/g,'')
      .replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
  const paragraph = p => '<w:p><w:r><w:t xml:space="preserve">'+escape(p.text || '')+'</w:t></w:r></w:p>'
  function block(b) {
    if (b.type === 'paragraph') return paragraph(b)
    if (b.type !== 'table') return ''
    return '<w:tbl><w:tblPr/><w:tblGrid/>'+b.rows.map(row =>
      '<w:tr>'+row.cells.map(c => '<w:tc>'+ (c.paragraphs.map(paragraph).join('') || '<w:p/>')+'</w:tc>').join('')+'</w:tr>'
    ).join('')+'</w:tbl>'
  }
  zip.file('[Content_Types].xml','<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>')
  zip.file('_rels/.rels','<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
  zip.file('word/document.xml','<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>'+src.blocks.map(block).join('')+'<w:sectPr/></w:body></w:document>')
  return zip.generateAsync({type:'arraybuffer'})
}

function presentation(buffer) {
  const src = parsePpt(buffer)
  const ppt = new PptxGenJS()
  ppt.defineLayout({name:'SOURCE',width:src.size.width/96,height:src.size.height/96})
  ppt.layout='SOURCE'
  for (const page of src.slides) {
    const slide = ppt.addSlide()
    function add(shape) {
      const text = shape.text
      if (text?.paragraphs?.length) {
        const b = shape.bounds
        const value = text.paragraphs.map(p=>p.runs.map(r=>r.text).join('')).join('\n')
        const style = text.paragraphs[0]?.runs?.[0]?.style || {}
        slide.addText(value,{x:b.x/96,y:b.y/96,w:b.width/96,h:b.height/96,
          fontSize:(style.fontSize || 24)*0.75, bold:!!style.bold,align:'left',color:'162C29'})
      }
      shape.children?.forEach(add)
    }
    page.shapes.forEach(add)
  }
  return ppt.write({outputType:'arraybuffer'})
}

export function convert(buffer, ext) {
  if (ext === 'doc') return word(buffer)
  if (ext === 'ppt') return presentation(buffer)
  const book = excel.read(buffer,{type:'array',cellStyles:true,cellFormula:true,cellNF:true})
  if (book.SheetNames.some(n => book.Sheets[n]['!protect'])) throw Error('工作表受保护')
  // The writer emits both level and outlineLevel for grouped columns.
  // Only outlineLevel is valid in SpreadsheetML.
  for (const name of book.SheetNames) {
    for (const col of book.Sheets[name]['!cols'] || []) {
      if (col && col.level != null) {
        col.outlineLevel = col.level
        delete col.level
      }
    }
  }
  return excel.write(book,{type:'array',bookType:'xlsx',cellStyles:true})
}
