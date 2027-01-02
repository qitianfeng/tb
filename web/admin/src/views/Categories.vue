<template>
  <div class="card">
    <h2>类目管理</h2>
    <div class="row">
      <input v-model="form.parentId" placeholder="父类目ID（可空）" />
      <input v-model="form.code" placeholder="编码" />
      <input v-model="form.name" placeholder="名称" />
      <input type="number" v-model.number="form.sort" placeholder="排序" style="width:80px" />
      <button @click="create">新建类目</button>
    </div>
    <table>
      <thead><tr><th>ID</th><th>编码</th><th>名称</th><th>父级</th><th>层级</th><th>排序</th><th>状态</th><th>操作</th></tr></thead>
      <tbody>
        <tr v-for="c in list" :key="c.id">
          <td>{{ c.id }}</td>
          <td><input v-model="c.code" style="width:100px" /></td>
          <td><input v-model="c.name" style="width:120px" /></td>
          <td>{{ c.parentId }}</td>
          <td>{{ c.level }}</td>
          <td><input type="number" v-model.number="c.sort" style="width:70px" /></td>
          <td>{{ c.status }}</td>
          <td class="row">
            <button @click="save(c)">保存</button>
            <button @click="toggle(c)">{{ c.status === 'ENABLED' ? '停用' : '启用' }}</button>
            <button @click="remove(c)">删除</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!list.length" class="muted">暂无类目</p>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { listCategories, createCategory, updateCategory, categoryStatus, deleteCategory } from '../api/admin'

const list = ref([])
const form = ref({ parentId: '', code: '', name: '', sort: 0 })
async function load() {
  try {
    const data = await listCategories()
    list.value = data.list || []
  } catch (e) { /* handled */ }
}
async function create() {
  try {
    await createCategory({
      parentId: form.value.parentId || null,
      code: form.value.code,
      name: form.value.name,
      sort: Number(form.value.sort) || 0
    })
    form.value = { parentId: '', code: '', name: '', sort: 0 }
    await load()
  } catch (e) { /* handled */ }
}
async function save(c) {
  try {
    await updateCategory(c.id, { code: c.code, name: c.name, sort: Number(c.sort) })
    await load()
  } catch (e) { /* handled */ }
}
async function toggle(c) {
  try {
    await categoryStatus(c.id, c.status !== 'ENABLED')
    await load()
  } catch (e) { /* handled */ }
}
async function remove(c) {
  try {
    await deleteCategory(c.id)
    await load()
  } catch (e) { /* handled */ }
}
onMounted(load)
</script>
