<template>
  <div class="card">
    <h2>购物车</h2>
    <div v-for="item in items" :key="item.cartItemId" class="card">
      <div class="row">
        <input type="checkbox" :checked="item.selected" @change="toggle(item, $event.target.checked)" />
        <span>{{ item.title }}</span>
        <span class="muted">{{ item.specText }}</span>
        <span>{{ formatMoney(item.price) }}</span>
        <input type="number" min="1" max="99" :value="item.quantity" style="width:60px" @change="changeQty(item, $event.target.value)" />
        <span v-if="!item.valid" class="muted">{{ item.invalidReason }}</span>
        <button @click="remove(item)">删除</button>
      </div>
    </div>
    <p v-if="!items.length" class="muted">购物车为空</p>
    <div class="row">
      <span>已选合计：{{ formatMoney(selectedAmount) }}</span>
      <button :disabled="!selectedIds.length" @click="checkout">去结算</button>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { getCart, updateCart, deleteCart, selectCart } from '../api/cart'
import { formatMoney } from '../utils/money'

const router = useRouter()
const items = ref([])
const selectedAmount = ref(0)
const selectedIds = computed(() => items.value.filter(i => i.selected && i.valid).map(i => i.cartItemId))

async function load() {
  try {
    const data = await getCart()
    items.value = data.items || []
    selectedAmount.value = data.selectedAmount || 0
  } catch (e) { /* handled */ }
}
async function toggle(item, selected) {
  try { await updateCart(item.cartItemId, { selected }); await load() } catch (e) { /* handled */ }
}
async function changeQty(item, value) {
  try { await updateCart(item.cartItemId, { quantity: Number(value) }); await load() } catch (e) { await load() }
}
async function remove(item) {
  try { await deleteCart(item.cartItemId); await load() } catch (e) { /* handled */ }
}
function checkout() {
  sessionStorage.setItem('tb_checkout_items', JSON.stringify(selectedIds.value))
  router.push('/checkout')
}
onMounted(load)
</script>
