<template>
  <view class="icp">
    <text class="icp-link" @click="openUrl(MIIT)">{{ ICP }}</text>
  </view>
</template>

<script setup lang="ts">
import { openUrl } from "../utils/format";

/** 网站备案号：工信部要求挂在页面底部，点开是工信部备案查询网站 */
const ICP = "豫ICP备2026059953号-1";
const MIIT = "https://beian.miit.gov.cn/";
</script>

<style scoped>
.icp { padding: 4px 0 16px; text-align: center; font-size: 12px; line-height: 1.6; }
.icp-link { color: var(--muted, #8a94a6); cursor: pointer; }
</style>
