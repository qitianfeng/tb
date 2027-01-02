import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import { useAuthStore } from './store/auth'

window.addEventListener('unhandledrejection', (e) => {
  e.preventDefault()
})
window.addEventListener('error', (e) => {
  e.preventDefault()
})

const app = createApp(App)
const pinia = createPinia()
app.use(pinia)
app.use(router)
useAuthStore(pinia).restore()
app.mount('#app')
