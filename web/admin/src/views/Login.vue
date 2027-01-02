<template>
  <div class="card" style="max-width:360px;margin:80px auto">
    <h2>平台后台登录</h2>
    <div><input v-model="phone" placeholder="管理员手机号" style="width:100%" /></div>
    <div><input v-model="password" type="password" placeholder="密码" style="width:100%" /></div>
    <button :disabled="loading" @click="submit">登录</button>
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
    router.push('/dashboard')
  } catch (e) { /* handled */ } finally { loading.value = false }
}
</script>
