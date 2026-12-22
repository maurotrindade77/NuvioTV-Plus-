const fs=require("node:fs"), http2=require("node:http2")
const d=process.env.LAB_TEMP
const listener=(req,res)=>{
 if(req.url.startsWith("/delivery/")) return segment(req,res)
 const [_,prefix,test,reader]=req.url.split("/")
 const h=req.headers
 const same=test==="private_same"
 const protocol=req.socket.encrypted?"https":"http"
 const ref=!!h.referer,origin=!!h.origin,auth=!!h.authorization,cookie=!!h.cookie,custom=!!h["x-test"],lang=h["accept-language"]==="pt-BR"
 const code=prefix==="routes"?307:(test==="secure_real404"?true:["origin","secure_origin","secure_missing","secure_decline","secure_changed"].includes(test)?!origin:test==="secure_sub"||test==="referer"||test==="keep"||test==="sitepath"?!ref:test==="lang"?!lang:false)?404:200
 fs.appendFileSync("out/routes-wire.csv",[prefix,test,reader,protocol,code,ref,origin,auth,cookie,custom,lang].join(",")+"\n")
 res.writeHead(code,code===307?{"location":(same||test==="keep"||test.startsWith("secure_")?"https://127.0.0.1:"+(same?srv:other).address().port:"http://127.0.0.1:"+plain.address().port)+"/target/"+test+"/"+reader}:{"content-type":"video/mp2t","cache-control":"no-store"})
 res.end(code===200?"fixture":"")
}
const plain=require("node:http").createServer(listener)
const other=require("node:https").createServer({key:fs.readFileSync(d+"/localhost.key"),cert:fs.readFileSync(d+"/localhost.pem")},listener)
plain.listen(0,"127.0.0.1")
other.listen(0,"127.0.0.1",()=>fs.writeFileSync(d+"/second",String(other.address().port)))

const srv=http2.createSecureServer({key:fs.readFileSync(d+"/localhost.key"),cert:fs.readFileSync(d+"/localhost.pem"),allowHTTP1:true})
srv.on("request",(req,res)=>{
 if(req.url.startsWith("/segments/")) return segment(req,res)
 if(req.url.startsWith("/routes/")||req.url.startsWith("/target/")) return listener(req,res)
 const ua=req.headers["user-agent"]==="NuvioPlayer/1.0"
 let status=req.url.startsWith("/rejeita428/") ? (ua?200:428) : req.httpVersionMajor===2 ? 200 : 426
 fs.appendFileSync("out/https.csv",[req.url,req.httpVersion,ua,status].join(",")+"\n")
 res.writeHead(status,{"content-type":"application/octet-stream","cache-control":"no-store"})
 res.end(status===200?"fixture":"")
})
srv.listen(0,"127.0.0.1",()=>fs.writeFileSync(d+"/port",String(srv.address().port)))

function segment(req,res){
 const [,where,test,v,file]=req.url.split("/")
 const target=where==="delivery"
 const h=req.headers, site=h.origin==="https://example.org", page=h.referer==="https://tv.example.org/"
 const privateHeaders=!!(h.authorization||h.cookie||h["x-test"])
 const allowed=test==="unavailable"?false:test==="privatepage"?h.referer==="https://example.org/private":test==="page"?page:site
 const code=target?(allowed?200:404):(file==="2.ts"?307:200)
 fs.appendFileSync("out/live-wire.csv",[test,v,where,file,code,site,page,privateHeaders].join(",")+"\n")
 const head={"cache-control":"no-store","content-type":file==="main.m3u8"?"application/vnd.apple.mpegurl":"video/mp2t"}
 if(code===307) head.location="https://127.0.0.1:"+other.address().port+"/delivery/"+test+"/"+v+"/"+file
 res.writeHead(code,head)
 if(code!==200) return res.end()
 if(file==="main.m3u8") return res.end("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:100\n"+[0,1,2].map(i=>"#EXTINF:3.003,\nhttps://127.0.0.1:"+srv.address().port+"/segments/"+test+"/"+v+"/"+i+".ts\n").join(""))
 res.end(fs.readFileSync(process.env.MEDIA+"/0000"+file))
}
fs.writeFileSync("out/live-wire.csv","case,reader,server,file,status,site,page,credentials\n")
