import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import './ui/theme.css'
import AdminApp from './app/AdminApp.vue'

const app = createApp(AdminApp)
app.use(ElementPlus, { locale: zhCn })
app.mount('#app')
