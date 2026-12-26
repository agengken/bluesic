const fs = require('fs');
function bytes(path){return fs.readFileSync(path).toString("base64")}
const html=fs.readFileSync("desktop/template.html","utf8")
  .replace("__WASM__",bytes("engine/target/wasm32-unknown-unknown/release/bluesic.wasm"))
  .replace("__ICON__",bytes("app/src/main/assets/icon.png"))
  .replace("__LICENSE__",()=>fs.readFileSync("app/src/main/assets/RUST-LICENSES.txt","utf8").replace(/&/g,"&amp;").replace(/</g,"&lt;"));
fs.writeFileSync("Bluesic-QR.html",html);
