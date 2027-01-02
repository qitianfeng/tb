<template>
  <div class="card">
    <h2>店铺审核</h2>
    <div class="row">
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option value="PENDING_REVIEW">PENDING_REVIEW</option>
        <option value="ACTIVE">ACTIVE</option>
        <option value="REJECTED">REJECTED</option>
      </select>
    </div>
    <table>
      <thead><tr><th>ID</th><th>店铺名</th><th>店主ID</th><th>状态</th><th>创建时间</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="s in list" :key="s.shopId">
          <td>{{ s.shopId }}</td>
          <td>{{ s.shopName }}</td>
          <td>{{ s.ownerId }}</td>
          <td>{{ s.status }}</td>
          <td>{{ s.createdAt }}</td>
          <td class="row" v-if="s.status === 'PENDING_REVIEW'">
            <input v-model="reasons[s.shopId]" placeholder="驳回理由" />
            <button @click="audit(s, true)">通过</button>
            <button @click="audit(s, false)">驳回</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!list.length" class="muted">暂无店铺</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listShops, auditShop } from '../api/admin'

const list = ref([])
const status = ref('')
const reasons = ref({})
async function load() {
  try {
    const data = await listShops({ status: status.value || undefined, page: 1, size: 50 })
    list.value = data.list || []
  } catch (e) { /* handled */ }
}
async function audit(s, approved) {
  try {
    await auditShop(s.shopId, { approved, reason: approved ? undefined : (reasons.value[s.shopId] || '') })
    await load()
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
