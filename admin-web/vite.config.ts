import {defineConfig,type ProxyOptions} from 'vite'
import vue from '@vitejs/plugin-vue'
import { bridgeAllowed } from './src/core/bridge.ts'
const port=process.env.PLATFORM_LOCAL_API_PORT??'31867'
if(!/^[1-9][0-9]{0,4}$/.test(port)||Number(port)<1024||Number(port)>65535)throw new Error('PLATFORM_LOCAL_API_PORT must be a local non-reserved TCP port')
const proxy:Record<string,ProxyOptions>={
  '^/platform-api/v1/(?:auth/(?:login|me|logout)|roles|admins(?:/[0-9]+/role-requests)?|admin-role-requests(?:/[0-9]+/approve)?|audit-logs|ops/[A-Za-z0-9._/-]+)(?:[?].*)?$':{
    target:'http://127.0.0.1:'+port,changeOrigin:false,ws:false,
    bypass(req){if(!bridgeAllowed(req.method,req.url))return false},
  },
}
export default defineConfig({
  base:'./',plugins:[vue()],esbuild:{drop:['console','debugger']},
  server:{host:'127.0.0.1',port:5178,strictPort:true,proxy,cors:false,headers:{'Referrer-Policy':'strict-origin'}},
  preview:{host:'127.0.0.1',port:4178,strictPort:true,proxy,cors:false,headers:{'Referrer-Policy':'strict-origin'}},
  build:{target:'es2022',sourcemap:false},
})
