import { fileViewerRenderers } from '@file-viewer/vite-plugin'
import { notices } from './notices.js'
export default {
  plugins: [fileViewerRenderers({formats:['doc','docx','ppt','pptx','xls','xlsx'], copyAssets:true}),
    {name:'office-notices',closeBundle:notices}],
  build: {outDir:'../app/build/generated/officeAssets/office',emptyOutDir:true,target:'chrome100'}
}
