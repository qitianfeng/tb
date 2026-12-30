<template>
  <div>
    <header class="topbar">
      <router-link to="/shop">店铺</router-link>
      <router-link to="/products">商品</router-link>
      <router-link to="/orders">订单</router-link>
      <router-link to="/refunds">退款</router-link>
      <router-link to="/messages">消息</router-link>
      <template v-if="auth.token">
        <span class="user">{{ auth.user?.nickname }}</span>
        <button @click="logout">退出</button>
      </template>
      <router-link v-else to="/login">登录</router-link>
    </header>
    <main class="main"><router-view /></main>
  </div>
</template>

<script setup>
import { useAuthStore } from './store/auth'
import { useRouter } from 'vue-router'

const auth = useAuthStore()
const router = useRouter()
function logout() {
  auth.logout()
  router.push('/login')
}
</script>

<style>
body { margin: 0; font-family: system-ui, -apple-system, 'PingFang SC', sans-serif; background: #f5f5f5; }
.topbar { display: flex; gap: 12px; align-items: center; padding: 10px 16px; background: #1677ff; color: #fff; }
.topbar a { color: #fff; text-decoration: none; }
.topbar .user { margin-left: auto; }
.topbar button { background: #fff; border: none; border-radius: 4px; padding: 4px 8px; cursor: pointer; }
.main { padding: 16px; max-width: 1080px; margin: 0 auto; }
.card { background: #fff; border-radius: 8px; padding: 16px; margin-bottom: 12px; }
.row { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.muted { color: #888; font-size: 12px; }
input, select, textarea { padding: 6px 8px; margin: 4px 0; }
button { cursor: pointer; }
</style>
