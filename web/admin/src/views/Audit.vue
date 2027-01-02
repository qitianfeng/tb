<template>
  <div class="card">
    <h2>审计日志</h2>
    <div class="row">
      <input v-model="filters.action" placeholder="动作" />
      <input v-model="filters.objectType" placeholder="对象类型" />
      <input v-model="filters.objectId" placeholder="对象ID" />
      <button @click="page = 1; load()">查询</button>
    </div>
    <table>
      <thead><tr><th>时间</th><th>操作人</th><th>角色</th><th>动作</th><th>对象</th><th>结果</th></tr></thead>
      <tbody>
        <tr v-for="l in list" :key="l.id">
          <td>{{ l.createdAt }}</td>
          <td>{{ l.actorId }}</td>
          <td>{{ l.actorRole }}</td>
          <td>{{ l.action }}</td>
          <td>{{ l.objectType }}:{{ l.objectId }}</td>
          <td>{{ l.result }}</td>
        </tr>
      </tbody>
    </table>
    <div class="row">
      <button :disabled="page <= 1" @click="page--; load()">上一页</button>
      <span>第 {{ page }} 页 / 共 {{ total }} 条</span>
      <button :disabled="page * size >= total" @click="page++; load()">下一页</button>
    </div>
    <p v-if="!list.length" class="muted">暂无审计日志</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listAuditLogs } from '../api/admin'

const list = ref([])
const total = ref(0)
const page = ref(1)
const size = 20
const filters = ref({ action: '', objectType: '', objectId: '' })
async function load() {
  try {
    const data = await listAuditLogs({
      action: filters.value.action || undefined,
      objectType: filters.value.objectType || undefined,
      objectId: filters.value.objectId || undefined,
      page: page.value,
      size
    })
    list.value = data.list || []
    total.value = data.total || 0
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
