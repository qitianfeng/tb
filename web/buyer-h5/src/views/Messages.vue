<template>
  <div class="card">
    <h2>站内信（未读 {{ unread }}）</h2>
    <div v-for="m in messages" :key="m.id" class="card">
      <div class="row">
        <strong>{{ m.title }}</strong>
        <span class="muted">{{ m.createdAt }}</span>
        <button v-if="!m.read" @click="mark(m)">标记已读</button>
      </div>
      <div>{{ m.content }}</div>
    </div>
    <p v-if="!messages.length" class="muted">暂无消息</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listMessages, unreadCount, readMessage } from '../api/message'

const messages = ref([])
const unread = ref(0)
async function load() {
  try {
    const data = await listMessages({ page: 1, size: 50 })
    messages.value = data.list || []
    unread.value = (await unreadCount()).count || 0
  } catch (e) { /* handled */ }
}
async function mark(m) {
  try { await readMessage(m.id); await load() } catch (e) { /* handled */ }
}
onMounted(load)
</script>
