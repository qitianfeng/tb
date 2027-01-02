<template>
  <div class="card">
    <h2>属性模板</h2>
    <div class="row">
      <input v-model="categoryId" placeholder="类目ID" />
      <button @click="load">查询属性</button>
    </div>
    <div class="row">
      <input v-model="form.name" placeholder="属性名" />
      <select v-model="form.type">
        <option value="TEXT">TEXT</option>
        <option value="SELECT">SELECT</option>
      </select>
      <label><input type="checkbox" v-model="form.required" /> 必填</label>
      <label><input type="checkbox" v-model="form.spec" /> 规格</label>
      <input v-model="optionsText" placeholder="可选值，逗号分隔" style="width:240px" />
      <button @click="create">新增属性</button>
    </div>
    <table>
      <thead><tr><th>ID</th><th>名称</th><th>类型</th><th>必填</th><th>规格</th><th>可选值</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="a in list" :key="a.id">
          <td>{{ a.id }}</td>
          <td>{{ a.name }}</td>
          <td>{{ a.type }}</td>
          <td>{{ a.required }}</td>
          <td>{{ a.spec }}</td>
          <td>{{ (a.options || []).map(o => o.value).join(',') }}</td>
          <td><button @click="remove(a)">删除</button></td>
        </tr>
      </tbody>
    </table>
    <p v-if="!list.length" class="muted">暂无属性</p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { listAttributes, createAttribute, deleteAttribute } from '../api/admin'

const categoryId = ref('')
const list = ref([])
const form = ref({ name: '', type: 'TEXT', required: false, spec: false })
const optionsText = ref('')
async function load() {
  if (!categoryId.value) return
  try { list.value = await listAttributes(categoryId.value) } catch (e) { list.value = [] }
}
async function create() {
  try {
    const options = optionsText.value.split(',').map(s => s.trim()).filter(Boolean)
      .map((value, i) => ({ value, sort: i }))
    await createAttribute(categoryId.value, {
      name: form.value.name,
      type: form.value.type,
      required: form.value.required,
      spec: form.value.spec,
      sort: 0,
      options
    })
    form.value = { name: '', type: 'TEXT', required: false, spec: false }
    optionsText.value = ''
    await load()
  } catch (e) { /* handled */ }
}
async function remove(a) {
  try { await deleteAttribute(categoryId.value, a.id); await load() } catch (e) { /* handled */ }
}
</script>
