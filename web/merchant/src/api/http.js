import axios from 'axios'

export const AUTH_KEY = 'tb_auth_merchant'

export function showToast(message) {
  let el = document.getElementById('tb-toast')
  if (!el) {
    el = document.createElement('div')
    el.id = 'tb-toast'
    el.style.cssText = 'position:fixed;top:16px;left:50%;transform:translateX(-50%);background:#333;color:#fff;padding:8px 16px;border-radius:4px;z-index:9999;max-width:90vw;'
    document.body.appendChild(el)
  }
  el.textContent = message
  el.style.display = 'block'
  clearTimeout(window.__tbToastTimer)
  window.__tbToastTimer = setTimeout(() => { el.style.display = 'none' }, 2500)
}

function clearAndRedirect() {
  localStorage.removeItem(AUTH_KEY)
  if (window.location.pathname !== '/login') {
    window.location.href = '/login'
  }
}

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080',
  timeout: 15000
})

http.interceptors.request.use((config) => {
  try {
    const raw = localStorage.getItem(AUTH_KEY)
    if (raw) {
      const auth = JSON.parse(raw)
      if (auth && auth.token) config.headers.Authorization = `Bearer ${auth.token}`
    }
  } catch (e) { /* ignore */ }
  return config
})

http.interceptors.response.use(
  (res) => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return body.data
      if (body.code === 40100) {
        clearAndRedirect()
        return Promise.reject(new Error(body.message || '未登录'))
      }
      showToast(body.message || '请求失败')
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return body
  },
  (err) => {
    const body = err.response && err.response.data
    if (body && body.code === 40100) {
      clearAndRedirect()
    } else if (body && body.message) {
      showToast(body.message)
    } else {
      showToast('网络异常')
    }
    return Promise.reject(err)
  }
)

export default http
