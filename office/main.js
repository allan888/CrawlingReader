import { mountViewer } from '@file-viewer/web'
const status = document.querySelector('#status')
const args = new URLSearchParams(location.search)
const ext = args.get('format')
function fail() {
  status.hidden = false
  status.textContent = '无法预览此文档，请检查格式、加密状态或文件是否损坏。'
}
async function start() {
  const response = await fetch('/document')
  if (!response.ok) return fail()
  const buffer = await response.arrayBuffer()
  status.hidden = true
  mountViewer(document.querySelector('#viewer'), {
    buffer, filename: 'document.' + ext,
    options: {
      locale: 'zh-CN', theme: args.get('theme'), zoomGestures: true, pageControls: true,
      toolbar: {download:false,print:false,exportHtml:false,theme:false,zoom:true,search:true}
    }
  }, {onError:fail})
}
start().catch(fail)
