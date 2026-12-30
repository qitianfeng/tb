<template>
  <div class="card">
    <h2>买家登录</h2>
    <div><input v-model="phone" placeholder="手机号" /></div>
    <div><input v-model="password" type="password" placeholder="密码" /></div>
    <button :disabled="loading" @click="submit">登录</button>
    <p class="muted">还没有账号？<router-link to="/register">去注册</router-link></p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { login } from '../api/auth'
import { useAuthStore } from '../store/auth'

const phone = ref('')
const password = ref('')
const loading = ref(false)
const router = useRouter()
const auth = useAuthStore()

async function submit() {
  loading.value = true
  try {
    const data = await login({ phone: phone.value, password: password.value })
    auth.login(data.token, data.user)
    router.push('/')
  } catch (e) {
    // http.js 已提示
  } finally {
    loading.value = false
  }
}
</script>
