<template>
  <div class="card">
    <div class="row">
      <h2>商品列表</h2>
      <router-link to="/products/new"><button>新建商品</button></router-link>
      <select v-model="status" @change="load">
        <option value="">全部</option>
        <option value="DRAFT">DRAFT</option>
        <option value="ON_SALE">ON_SALE</option>
        <option value="OFF_SALE">OFF_SALE</option>
      </select>
    </div>
    <div v-for="p in products" :key="p.spuId" class="card">
      <div class="row">
        <span>{{ p.title || '(无标题)' }}</span>
        <span>{{ p.status }}</span>
        <span class="muted">销量 {{ p.soldCount }}</span>
        <router-link :to="`/products/${p.spuId}/edit`"><button>编辑</button></router-link>
        <button v-if="['DRAFT','OFF_SALE'].includes(p.status)" @click="on(p)">上架</button>
        <button v-if="p.status === 'ON_SALE'" @click="off(p)">下架</button>
      </div>
    </div>
    <p v-if="!products.length" class="muted">暂无商品</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listProducts, onSale, offSale } from '../api/product'

const products = ref([])
const status = ref('')
async function load() {
  try {
    const data = await listProducts({ status: status.value || undefined, page: 1, size: 50 })
    products.value = data.list || []
  } catch (e) { /* handled */ }
}
async function on(p) {
  try { await onSale(p.spuId); await load() } catch (e) { /* handled */ }
}
async function off(p) {
  try { await offSale(p.spuId); await load() } catch (e) { /* handled */ }
}
onMounted(load)
</script>
