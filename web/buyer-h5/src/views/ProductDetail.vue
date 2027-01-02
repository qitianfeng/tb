<template>
  <div v-if="product" class="card">
    <h2>{{ product.title }}</h2>
    <div class="row">
      <img v-if="product.images?.[0]" :src="product.images[0]" style="width:200px;height:200px;object-fit:cover" />
      <div>
        <div>类目：{{ product.category?.name }}</div>
        <div>店铺：{{ product.shop?.name }}</div>
        <div>运费：{{ formatMoney(product.shop?.shippingFee) }}</div>
        <div v-for="a in product.attributes" :key="a.attributeId">{{ a.name }}：{{ a.value }}</div>
      </div>
    </div>
    <h3>选择规格</h3>
    <div v-for="s in product.skus" :key="s.skuId" class="card" style="cursor:pointer">
      <div class="row">
        <span>{{ s.specs.map(x => `${x.name}:${x.value}`).join(' / ') || '默认' }}</span>
        <span>{{ formatMoney(s.price) }}</span>
        <span class="muted">可售 {{ s.availableStock }}</span>
        <button :disabled="!s.available" @click="add(s)">加入购物车</button>
      </div>
    </div>
  </div>
  <div v-else class="card">加载中...</div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { productDetail } from '../api/product'
import { addCart } from '../api/cart'
import { formatMoney } from '../utils/money'

const route = useRoute()
const product = ref(null)
onMounted(async () => {
  try { product.value = await productDetail(route.params.spuId) } catch (e) { /* handled */ }
})
async function add(sku) {
  try {
    await addCart({ skuId: sku.skuId, quantity: 1 })
    alert('已加入购物车')
  } catch (e) { /* handled */ }
}
</script>
