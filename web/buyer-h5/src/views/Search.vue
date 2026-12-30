<template>
  <div class="card">
    <div class="row">
      <input v-model="keyword" placeholder="关键词" @keyup.enter="load" />
      <select v-model="sort" @change="load">
        <option value="default">默认</option>
        <option value="price_asc">价格升序</option>
        <option value="price_desc">价格降序</option>
        <option value="sales_desc">销量降序</option>
      </select>
      <button @click="load">搜索</button>
    </div>
    <p class="muted">共 {{ total }} 件</p>
    <div v-for="p in products" :key="p.spuId" class="card" style="cursor:pointer" @click="open(p.spuId)">
      <div class="row">
        <img v-if="p.image" :src="p.image" style="width:80px;height:80px;object-fit:cover" />
        <div>
          <div>{{ p.title }}</div>
          <div>{{ formatMoney(p.minPrice) }} - {{ formatMoney(p.maxPrice) }}</div>
          <div class="muted">销量 {{ p.soldCount }}</div>
        </div>
      </div>
    </div>
    <div class="row">
      <button :disabled="page <= 1" @click="page--; load()">上一页</button>
      <span>第 {{ page }} 页</span>
      <button :disabled="page * size >= total" @click="page++; load()">下一页</button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { searchProducts } from '../api/product'
import { formatMoney } from '../utils/money'

const route = useRoute()
const router = useRouter()
const keyword = ref(route.query.keyword || '')
const categoryId = ref(route.query.categoryId || '')
const sort = ref('default')
const page = ref(1)
const size = 20
const total = ref(0)
const products = ref([])

async function load() {
  try {
    const data = await searchProducts({
      keyword: keyword.value || undefined,
      categoryId: categoryId.value || undefined,
      sort: sort.value,
      page: page.value,
      size
    })
    products.value = data.list || []
    total.value = data.total || 0
  } catch (e) { /* handled */ }
}
function open(spuId) { router.push(`/product/${spuId}`) }
onMounted(load)
</script>
