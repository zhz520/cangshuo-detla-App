import {defineConfig,type ProxyOptions} from 'vite'
import vue from '@vitejs/plugin-vue'
import { bridgeRequestAllowed } from './src/core/bridge.ts'
const port=process.env.PLATFORM_LOCAL_API_PORT??'31867'
if(!/^[1-9][0-9]{0,4}$/.test(port)||Number(port)<1024||Number(port)>65535)throw new Error('PLATFORM_LOCAL_API_PORT must be a local non-reserved TCP port')
const proxy:Record<string,ProxyOptions>={
  // Intercept reserved namespaces before SPA fallback. Only a canonical platform
  // request approved by the same pathFor manifest as the client can leave Vite.
  '^/(?:platform-api|merchant-api|api|media)(?:[/?]|$)':{
    target:'http://127.0.0.1:'+port,changeOrigin:false,ws:false,followRedirects:false,
    bypass(req){
      if(Object.values(req.headersDistinct).some(values=>values&&values.length>1)||
        !bridgeRequestAllowed(req.method,req.url,req.headers,req.socket.localPort))return false
    },
    configure(proxy){
      proxy.on('proxyRes',res=>{
        const sc=res.headers['set-cookie']
        if(Array.isArray(sc)){
          const kept=sc.filter(v=>/^delta_plat_sid=/i.test(v))
          if(kept.length)res.headers['set-cookie']=kept
          else delete res.headers['set-cookie']
        }
      })
    },
  },
}
export default defineConfig({
  base:'./',plugins:[vue()],esbuild:{drop:['console','debugger']},
  server:{host:'127.0.0.1',port:5178,strictPort:true,proxy,cors:false,headers:{'Referrer-Policy':'strict-origin'}},
  preview:{host:'127.0.0.1',port:4178,strictPort:true,proxy,cors:false,headers:{'Referrer-Policy':'strict-origin'}},
  build:{target:'es2022',sourcemap:false},
})
