
import {defineConfig,type ProxyOptions} from 'vite'
import vue from '@vitejs/plugin-vue'
import {merchantBrowserSetCookie,merchantRequestAllowed} from './src/core/bridge.ts'
const port=process.env.MERCHANT_LOCAL_API_PORT??'31867'
if(!/^[1-9][0-9]{0,4}$/.test(port)||Number(port)>65535||Number(port)<1024) throw new Error('MERCHANT_LOCAL_API_PORT must be a local non-reserved TCP port')
const loopback='http://127.0.0.1:'+port
const http:ProxyOptions={
  target:loopback,changeOrigin:false,ws:false,followRedirects:false,
  bypass(req){
    if(Object.values(req.headersDistinct).some(values=>values&&values.length>1)||
      !merchantRequestAllowed(req.method,req.url,req.headers,req.socket.localPort))return false
    // Public media and ticket-only WebSockets do not send an account cookie upstream.
    if(req.url?.startsWith('/media/public/')||req.url==='/merchant-api/v1/ws/chat')delete req.headers.cookie
  },
  configure(proxy){
    proxy.on('proxyRes',(res,req)=>{
      const value=merchantBrowserSetCookie(req.method,req.url,res.headers['set-cookie'])
      if(value)res.headers['set-cookie']=[value]
      else delete res.headers['set-cookie']
    })
  },
}
const proxy:Record<string,ProxyOptions>={
  '^/merchant-api/v1/ws/chat$':{...http,ws:true,rewriteWsOrigin:false},
  '^/(?:merchant-api|platform-api|api|media)(?:[/?]|$)':http,
}
export default defineConfig({
  base:'./',
  plugins:[vue()],
  server:{host:'127.0.0.1',port:5177,strictPort:true,proxy,cors:false},
  preview:{host:'127.0.0.1',port:4177,strictPort:true,proxy,cors:false},
  build:{target:'es2022',sourcemap:false},
})
