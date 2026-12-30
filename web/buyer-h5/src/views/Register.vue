<template>
  <div class="card">
    <h2>买家注册</h2>
    <div><input v-model="phone" placeholder="手机号" /></div>
    <div><input v-model="password" type="password" placeholder="密码（8-32位，含字母和数字）" /></div>
    <div><input v-model="nickname" placeholder="昵称" /></div>
    <button :disabled="loading" @click="submit">注册</button>
    <p class="muted">已有账号？<router-link to="/login">去登录</router-link></p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { register } from '../api/auth'

const phone = ref('')
const password = ref('')
const nickname = ref('')
const loading = ref(false)
const router = useRouter()

async function submit() {
  loading.value = true
  try {
    await register({ phone: phone.value, password: password.value, nickname: nickname.value })
    router.push('/login')
  } catch (e) {
    // http.js 已提示
  } finally {
    loading.value = false
  }
}
</script>
