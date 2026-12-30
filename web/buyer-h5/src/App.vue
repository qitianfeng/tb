<template>
  <div class="app">
    <header class="topbar">
      <router-link to="/">首页</router-link>
      <router-link to="/cart">购物车</router-link>
      <router-link to="/orders">订单</router-link>
      <router-link to="/messages">消息</router-link>
      <template v-if="auth.token">
        <span class="user">{{ auth.user?.nickname }}</span>
        <button @click="logout">退出</button>
      </template>
      <template v-else>
        <router-link to="/login">登录</router-link>
        <router-link to="/register">注册</router-link>
      </template>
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
.topbar { display: flex; gap: 12px; align-items: center; padding: 10px 16px; background: #ff5000; color: #fff; }
.topbar a { color: #fff; text-decoration: none; }
.topbar .user { margin-left: auto; }
.topbar button { background: #fff; border: none; border-radius: 4px; padding: 4px 8px; cursor: pointer; }
.main { padding: 16px; max-width: 960px; margin: 0 auto; }
.card { background: #fff; border-radius: 8px; padding: 16px; margin-bottom: 12px; }
button { cursor: pointer; }
input, select, textarea { padding: 6px 8px; margin: 4px 0; }
.row { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.muted { color: #888; font-size: 12px; }
</style>
