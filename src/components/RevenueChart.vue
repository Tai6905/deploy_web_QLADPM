<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { money } from '../data';
const props = defineProps<{ days: Array<{ date: string; revenue: number }>; range: '7d' | '30d' | '90d'; loading: boolean }>();
const emit = defineEmits<{ 'update:range': [value: '7d' | '30d' | '90d'] }>();
const selected = ref(0);
watch(() => props.days, days => { selected.value = Math.max(0, days.length - 1); }, { immediate: true });
const maximum = computed(() => Math.max(1, ...props.days.map(day => day.revenue)));
const points = computed(() => props.days.map((day, index) => ({ ...day, x: 20 + index * 660 / Math.max(props.days.length - 1, 1), y: 175 - day.revenue / maximum.value * 145 })));
const line = computed(() => points.value.map(point => `${point.x},${point.y}`).join(' '));
const ticks = computed(() => points.value.filter((_point,index) => index === 0 || index === points.value.length - 1 || index % Math.max(1, Math.ceil(points.value.length / 6)) === 0));
const current = computed(() => points.value[selected.value]);
const date = (value: string) => value.slice(5).split('-').reverse().join('/');
</script>
<template>
  <div class="revenue-widget" :aria-busy="loading">
    <label class="revenue-range">Khoảng thời gian<select :value="range" :disabled="loading" @change="emit('update:range', ($event.target as HTMLSelectElement).value as '7d' | '30d' | '90d')"><option value="7d">7 ngày gần nhất</option><option value="30d">30 ngày gần nhất</option><option value="90d">90 ngày gần nhất</option></select></label>
    <p v-if="loading" role="status">Đang cập nhật doanh thu…</p>
    <template v-else-if="days.length"><p class="revenue-inspection" aria-live="polite">{{ current ? `${date(current.date)}: ${money(current.revenue)}` : 'Chọn một ngày để xem doanh thu' }}</p><svg viewBox="0 0 700 210" role="group" aria-label="Doanh thu theo ngày. Dùng Tab để chọn ngày."><line x1="20" y1="175" x2="680" y2="175" stroke="#d9e0d8" /><polyline :points="line" fill="none" stroke="#1d6957" stroke-width="3" /><circle v-for="(point, index) in points" :key="point.date" :cx="point.x" :cy="point.y" :r="selected === index ? 5 : 3" fill="#1d6957" tabindex="0" role="button" :aria-label="`${date(point.date)}: ${money(point.revenue)}`" @focus="selected = index" @mouseenter="selected = index" @click="selected = index" @keydown.enter="selected = index" @keydown.space.prevent="selected = index"><title>{{ date(point.date) }}: {{ money(point.revenue) }}</title></circle><text v-for="point in ticks" :key="point.date" :x="point.x" y="202" text-anchor="middle">{{ date(point.date) }}</text></svg><p v-if="!days.some(day => day.revenue > 0)" class="muted-cell">Chưa có doanh thu đã thanh toán trong khoảng thời gian này.</p><details class="revenue-data"><summary>Xem số liệu từng ngày</summary><div class="table-scroll"><table><thead><tr><th>NGÀY</th><th>DOANH THU</th></tr></thead><tbody><tr v-for="day in days" :key="day.date"><td>{{ date(day.date) }}</td><td>{{ money(day.revenue) }}</td></tr></tbody></table></div></details></template>
    <p v-else class="feature-empty">Chưa tải được số liệu doanh thu.</p>
  </div>
</template>
