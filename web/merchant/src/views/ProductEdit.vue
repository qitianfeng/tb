<template>
  <div class="card">
    <h2>{{ spuId ? '编辑商品' : '新建商品' }}</h2>
    <div class="row">
      <select v-model="form.categoryId" @change="loadAttributes">
        <option value="">选择类目</option>
        <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}（{{ c.level }}级）</option>
      </select>
      <input v-model="form.title" placeholder="标题" style="width:300px" />
      <input v-model="image" placeholder="图片URL" style="width:300px" />
    </div>
    <div v-if="attributes.length">
      <h3>商品属性</h3>
      <div v-for="a in attributes.filter(x => !x.spec)" :key="a.id" class="row">
        <span>{{ a.name }}{{ a.required ? '*' : '' }}</span>
        <select v-if="a.type === 'SELECT'" v-model="attrValues[a.id]">
          <option value="">请选择</option>
          <option v-for="o in a.options" :key="o.id" :value="o.value">{{ o.value }}</option>
        </select>
        <input v-else v-model="attrValues[a.id]" />
      </div>
    </div>
    <div v-if="attributes.length">
      <h3>SKU</h3>
      <div v-for="(s, idx) in form.skus" :key="idx" class="card">
        <div class="row">
          <template v-for="a in attributes.filter(x => x.spec)" :key="a.id">
            <span>{{ a.name }}</span>
            <select v-model="s.specs[a.id]">
              <option value="">请选择</option>
              <option v-for="o in a.options" :key="o.id" :value="o.value">{{ o.value }}</option>
            </select>
          </template>
          <input type="number" v-model.number="s.price" placeholder="价格（分）" />
          <input type="number" v-model.number="s.stock" placeholder="库存" />
          <button @click="form.skus.splice(idx, 1)">删除SKU</button>
        </div>
      </div>
      <button @click="addSku">添加SKU</button>
    </div>
    <div class="row" style="margin-top:12px">
      <button :disabled="loading" @click="save">保存草稿</button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { categoryTree, categoryAttributes, getProduct, createProduct, updateProduct } from '../api/product'

const route = useRoute()
const router = useRouter()
const spuId = route.params.spuId
const categories = ref([])
const attributes = ref([])
const attrValues = ref({})
const image = ref('')
const form = ref({ categoryId: '', title: '', skus: [] })
const loading = ref(false)

function flatten(tree, out = []) {
  for (const c of tree || []) {
    out.push(c)
    flatten(c.children, out)
  }
  return out
}
async function loadCategories() {
  try {
    const tree = await categoryTree()
    categories.value = flatten(tree)
  } catch (e) { /* handled */ }
}
async function loadAttributes() {
  if (!form.value.categoryId) { attributes.value = []; return }
  try {
    attributes.value = await categoryAttributes(form.value.categoryId)
  } catch (e) { attributes.value = [] }
}
function addSku() {
  form.value.skus.push({ price: 0, stock: 0, specs: {} })
}
async function loadProduct() {
  if (!spuId) { addSku(); return }
  try {
    const p = await getProduct(spuId)
    form.value.categoryId = p.categoryId
    form.value.title = p.title
    image.value = (p.images || [])[0] || ''
    await loadAttributes()
    for (const a of p.attributes || []) attrValues.value[a.attributeId] = a.value
    form.value.skus = (p.skus || []).map(s => ({
      skuId: s.skuId,
      price: s.price,
      stock: s.stock,
      specs: Object.fromEntries((s.specs || []).map(x => [x.attributeId, x.value]))
    }))
    if (!form.value.skus.length) addSku()
  } catch (e) { addSku() }
}
async function save() {
  loading.value = true
  try {
    const body = {
      categoryId: form.value.categoryId,
      title: form.value.title,
      images: image.value ? [image.value] : [],
      attributes: Object.entries(attrValues.value)
        .filter(([, v]) => v !== '' && v !== null && v !== undefined)
        .map(([attributeId, value]) => ({ attributeId, value })),
      skus: form.value.skus.map(s => ({
        skuId: s.skuId,
        price: Number(s.price),
        stock: Number(s.stock),
        specs: Object.entries(s.specs || {})
          .filter(([, v]) => v !== '' && v !== null && v !== undefined)
          .map(([attributeId, value]) => ({ attributeId, value }))
      }))
    }
    if (spuId) await updateProduct(spuId, body)
    else await createProduct(body)
    router.push('/products')
  } catch (e) { /* handled */ } finally { loading.value = false }
}
onMounted(async () => {
  await loadCategories()
  await loadProduct()
})
</script>
