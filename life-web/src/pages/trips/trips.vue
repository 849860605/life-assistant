<template>
  <Shell active="trips">
    <view class="page-wrap">
      <view class="head">
        <text class="page-title">我的行程</text>
        <text class="link" @click="toSchedule">‹ 回到今天</text>
      </view>
      <TripsView ref="view" />
    </view>
  </Shell>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { onShow } from "@dcloudio/uni-app";
import Shell from "../../components/Shell.vue";
import TripsView from "../../components/TripsView.vue";

/** 我的行程：单独的行程列表页，页头可以回到"今天"。列表内容在 TripsView 里，和日程页共用。 */
const view = ref<InstanceType<typeof TripsView> | null>(null);
let shown = false;

// 第一次由列表自己加载，之后回到页面再刷新
onShow(() => {
  if (shown) view.value?.load();
  shown = true;
});

function toSchedule() {
  uni.reLaunch({ url: "/pages/schedule/schedule" });
}
</script>

<style scoped>
.head { display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.head .link { white-space: nowrap; }
</style>
