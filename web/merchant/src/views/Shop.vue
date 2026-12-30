<template>
  <div class="card">
    <h2>我的店铺</h2>
    <div v-if="shop">
      <div>店铺名：{{ shop.shopName }}</div>
      <div>状态：{{ shop.status }}</div>
      <div v-if="shop.rejectReason">驳回理由：{{ shop.rejectReason }}</div>
      <div>运费（分）：{{ shop.shippingFee }}</div>
      <div class="row" v-if="shop.status === 'ACTIVE'">
        <input type="number" v-model.number="fee" placeholder="运费 0-99999" />
        <button @click="saveFee">保存运费</button>
      </div>
      <div v-if="shop.status === 'REJECTED'">
        <h3>重新提交</h3>
        <div class="row">
          <input v-model="form.shopName" placeholder="店铺名" />
          <input v-model="form.mainCategoryId" placeholder="主营类目ID" />
          <input v-model="form.contactName" placeholder="联系人" />
          <input v-model="form.contactPhone" placeholder="联系电话" />
          <button @click="resubmit">重新提交</button>
        </div>
      </div>
    </div>
    <div v-else>
      <h3>提交入驻申请</h3>
      <div class="row">
        <input v-model="form.shopName" placeholder="店铺名" />
        <input v-model="form.mainCategoryId" placeholder="主营类目ID" />
        <input v-model="form.contactName" placeholder="联系人" />
        <input v-model="form.contactPhone" placeholder="联系电话" />
        <button @click="apply">提交入驻</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { myShop, applyShop, resubmitShop, updateShipping } from '../api/shop'

const shop = ref(null)
const fee = ref(0)
const form = ref({ shopName: '', mainCategoryId: '', contactName: '', contactPhone: '' })

async function load() {
  try {
    shop.value = await myShop()
    fee.value = shop.value.shippingFee
    form.value = {
      shopName: shop.value.shopName,
      mainCategoryId: shop.value.mainCategoryId,
      contactName: shop.value.contactName,
      contactPhone: shop.value.contactPhone
    }
  } catch (e) {
    shop.value = null
  }
}
async function apply() {
  try { await applyShop(form.value); await load() } catch (e) { /* handled */ }
}
async function resubmit() {
  try { await resubmitShop(form.value); await load() } catch (e) { /* handled */ }
}
async function saveFee() {
  try { await updateShipping(Number(fee.value)); await load() } catch (e) { /* handled */ }
}
onMounted(load)
</script>
