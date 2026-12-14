
import {defineConfig,type ProxyOptions} from 'vite'
import vue from '@vitejs/plugin-vue'
const port=process.env.MERCHANT_LOCAL_API_PORT??'31867'
if(!/^[1-9][0-9]{0,4}$/.test(port)||Number(port)>65535||Number(port)<1024) throw new Error('MERCHANT_LOCAL_API_PORT must be a local non-reserved TCP port')
const loopback='http://127.0.0.1:'+port
const proxy:Record<string,ProxyOptions>={
  '^/merchant-api/v1(?:/|$)':{target:loopback,changeOrigin:false,ws:true,rewriteWsOrigin:false},
  '^/media/public/[0-9a-f]{64}\\.(?:jpg|png|wav|m4a)$':{target:loopback,changeOrigin:false},
}
export default defineConfig({
  base:'./',
  plugins:[vue()],
  server:{host:'127.0.0.1',port:5177,strictPort:true,proxy,cors:false},
  preview:{host:'127.0.0.1',port:4177,strictPort:true,proxy,cors:false},
  build:{target:'es2022',sourcemap:false},
})
