<template>
  <div>
    <div class="card">
      <div class="row">
        <input v-model="keyword" placeholder="搜索商品" @keyup.enter="goSearch" />
        <button @click="goSearch">搜索</button>
      </div>
      <div class="row" style="margin-top:8px">
        <button v-for="c in tree" :key="c.id" @click="goCategory(c)">{{ c.name }}</button>
      </div>
    </div>
    <div class="card">
      <h3>推荐商品</h3>
      <div class="row">
        <div v-for="p in products" :key="p.spuId" class="product" @click="open(p.spuId)">
          <img v-if="p.image" :src="p.image" style="width:120px;height:120px;object-fit:cover" />
          <div>{{ p.title }}</div>
          <div>{{ formatMoney(p.minPrice) }} 起</div>
        </div>
      </div>
      <p v-if="!products.length" class="muted">暂无商品</p>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { categoryTree, searchProducts } from '../api/product'
import { formatMoney } from '../utils/money'

const router = useRouter()
const keyword = ref('')
const tree = ref([])
const products = ref([])

async function load() {
  try {
    tree.value = await categoryTree()
    const data = await searchProducts({ page: 1, size: 20 })
    products.value = data.list || []
  } catch (e) { /* handled */ }
}
function goSearch() {
  router.push({ path: '/search', query: { keyword: keyword.value } })
}
function goCategory(c) {
  router.push({ path: '/search', query: { categoryId: c.id } })
}
function open(spuId) {
  router.push(`/product/${spuId}`)
}
onMounted(load)
</script>

<style scoped>
.product { width: 150px; cursor: pointer; }
</style>
