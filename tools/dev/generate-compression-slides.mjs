// Generate immutable illustrations from the retained original's canvas slideshow, offline.
import fs from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';
const root=path.resolve(import.meta.dirname,'../..');
const source=path.join(root,'resources/programs/20260907Datenkompression');
const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||chromium.executablePath(),args:['--no-sandbox']});
// The stage is wider than a slide's content: each picture is cut to its content (everything not white), so that it
// stands centered where the workbook shows it.
async function trimmed(png){
 const page=await browser.newPage();
 const data=await page.evaluate(async source=>{
  const image=new Image();image.src=source;await image.decode();
  const canvas=document.createElement('canvas');canvas.width=image.width;canvas.height=image.height;
  const context=canvas.getContext('2d');context.drawImage(image,0,0);
  const pixels=context.getImageData(0,0,canvas.width,canvas.height).data;
  let left=canvas.width,top=canvas.height,right=-1,bottom=-1;
  for(let y=0;y<canvas.height;y++)for(let x=0;x<canvas.width;x++){
   const at=(y*canvas.width+x)*4;
   if(pixels[at]<245||pixels[at+1]<245||pixels[at+2]<245){left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y)}
  }
  const cut=document.createElement('canvas');cut.width=right-left+1;cut.height=bottom-top+1;
  cut.getContext('2d').drawImage(canvas,left,top,cut.width,cut.height,0,0,cut.width,cut.height);
  return cut.toDataURL('image/png').split(',')[1];
 },'data:image/png;base64,'+png.toString('base64'));
 await page.close();
 return Buffer.from(data,'base64');
}
try {
 const page=await browser.newPage({viewport:{width:1100,height:900}});
 await page.setContent('<div id="widget-s2-jpeg-slideshow"></div>');
 await page.evaluate(() => {window.getLangValue=(obj,key)=>key.split('.').reduce((v,k)=>v?.[k],obj)});
 for(const file of ['lang/de.js','js/step-slideshow.js','js/jpeg-intro-slideshow.js'])await page.addScriptTag({content:await fs.readFile(path.join(source,file),'utf8')});
 const jpg=await fs.readFile(path.join(root,'resources/workbookresources/compression/source-cat.jpg'));
 await page.evaluate(data=>{window.KATZE_DATA_URL=data;setupJPEGIntroSlideshow(window.LANG_DE)},'data:image/jpeg;base64,'+jpg.toString('base64'));
 await page.locator('.step-slideshow-next').waitFor();
 for(let i=0;i<6;i++){
  const shot=await page.locator('.step-slideshow-stage').screenshot();
  await fs.writeFile(path.join(root,`resources/workbookresources/compression/jpeg-slide-${i+1}.png`),await trimmed(shot));
  if(i<5)await page.locator('.step-slideshow-next').click();
 }
} finally {await browser.close()}
