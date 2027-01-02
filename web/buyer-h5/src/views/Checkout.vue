<template>
  <div class="card">
    <h2>确认订单</h2>
    <div v-for="item in items" :key="item.cartItemId" class="row">
      <span>{{ item.title }}</span><span>{{ formatMoney(item.price) }} × {{ item.quantity }}</span>
    </div>
    <h3>收货地址</h3>
    <div class="row">
      <input v-model="address.receiver" placeholder="收货人" />
      <input v-model="address.phone" placeholder="手机号" />
    </div>
    <div class="row">
      <input v-model="address.province" placeholder="省" />
      <input v-model="address.city" placeholder="市" />
      <input v-model="address.district" placeholder="区" />
    </div>
    <input v-model="address.detail" placeholder="详细地址" style="width:100%" />
    <p>商品金额（服务端计算）：{{ formatMoney(itemAmount) }}，运费以订单为准</p>
    <button :disabled="loading" @click="submit">提交订单</button>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { getCart } from '../api/cart'
import { createOrder } from '../api/order'
import { createPayment } from '../api/payment'
import { formatMoney } from '../utils/money'

const router = useRouter()
const items = ref([])
const address = ref({ receiver: '', phone: '', province: '', city: '', district: '', detail: '' })
const loading = ref(false)
const itemAmount = computed(() => items.value.reduce((s, i) => s + i.price * i.quantity, 0))
const ids = ref([])

onMounted(async () => {
  try {
    const saved = JSON.parse(sessionStorage.getItem('tb_checkout_items') || '[]')
    const data = await getCart()
    items.value = (data.items || []).filter(i => saved.includes(i.cartItemId))
    ids.value = items.value.map(i => i.cartItemId)
  } catch (e) { /* handled */ }
})

async function submit() {
  loading.value = true
  try {
    const idemKey = (crypto.randomUUID && crypto.randomUUID()) || String(Date.now())
    const data = await createOrder({ source: 'CART', cartItemIds: ids.value, address: address.value }, idemKey)
    const orders = data.orders || []
    if (orders.length === 1) {
      const pay = await createPayment(orders[0].orderNo)
      router.push(`/pay/${pay.paymentNo}`)
    } else {
      router.push('/orders')
    }
  } catch (e) { /* handled */ } finally {
    loading.value = false
  }
}
</script>
