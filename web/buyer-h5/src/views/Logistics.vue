<template>
  <div class="card">
    <h2>物流轨迹</h2>
    <div v-if="info">
      <div>{{ info.company }} {{ info.trackingNo }}</div>
      <div v-for="n in info.nodes" :key="n.time + n.status" class="muted">{{ n.time }} {{ n.status }} {{ n.description }}</div>
    </div>
    <div v-else>暂无物流信息</div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { orderLogistics } from '../api/order'

const route = useRoute()
const info = ref(null)
onMounted(async () => {
  try { info.value = await orderLogistics(route.params.orderNo) } catch (e) { /* handled */ }
})
</script>
