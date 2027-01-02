<template>
  <div>
    <header class="topbar">
      <strong>平台后台</strong>
      <router-link to="/categories">类目管理</router-link>
      <router-link to="/attributes">属性模板</router-link>
      <router-link to="/shops">店铺审核</router-link>
      <router-link to="/refunds">退款仲裁</router-link>
      <router-link to="/audit">审计日志</router-link>
      <router-link to="/dashboard">看板</router-link>
      <span style="margin-left:auto">{{ auth.user?.nickname }}</span>
      <button @click="logout">退出</button>
    </header>
    <main style="padding:16px;max-width:1200px;margin:0 auto"><router-view /></main>
  </div>
</template>

<script setup>
import { useAuthStore } from '../store/auth'
import { useRouter } from 'vue-router'

const auth = useAuthStore()
const router = useRouter()
function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<style scoped>
.topbar { display:flex; gap:14px; align-items:center; padding:10px 16px; background:#001529; color:#fff; }
.topbar a { color:#fff; text-decoration:none; }
.topbar button { background:#fff; border:none; border-radius:4px; padding:4px 8px; cursor:pointer; }
</style>
