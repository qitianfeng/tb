import { defineStore } from 'pinia'
import { AUTH_KEY } from '../api/http'

export const useAuthStore = defineStore('auth', {
  state: () => ({ token: null, user: null }),
  actions: {
    restore() {
      try {
        const raw = localStorage.getItem(AUTH_KEY)
        if (raw) {
          const data = JSON.parse(raw)
          this.token = data.token || null
          this.user = data.user || null
        }
      } catch (e) {
        this.token = null
        this.user = null
      }
    },
    login(token, user) {
      this.token = token
      this.user = user
      localStorage.setItem(AUTH_KEY, JSON.stringify({ token, user }))
    },
    logout() {
      this.token = null
      this.user = null
      localStorage.removeItem(AUTH_KEY)
    }
  }
})
