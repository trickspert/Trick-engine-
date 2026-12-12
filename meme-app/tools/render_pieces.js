const { chromium } = require('playwright');
const fs=require('fs');
(async()=>{
 const b=await chromium.launch(); const p=await b.newPage({viewport:{width:256,height:256}});
 for (const f of fs.readdirSync('pieces_svg')) {
   const svg=fs.readFileSync('pieces_svg/'+f,'utf8').replace('width="45" height="45"','width="256" height="256"');
   await p.setContent(`<html><body style="margin:0;background:transparent">${svg}</body></html>`);
   await p.locator('svg').screenshot({path:'png/'+f.replace('.svg','.png'),omitBackground:true});
 }
 await b.close();
})();
