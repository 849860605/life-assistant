import { defineConfig, loadEnv } from "vite";
import uni from "@dcloudio/vite-plugin-uni";

// 开发时把 /api 转发到后端，前端用相对路径请求，不需要配跨域。后端地址用 VITE_API_TARGET 改
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "");
  // App（APK）里没有"同源"，相对路径的 /api 发不出去：不管是 HBuilderX 真机运行还是 build:app 打包，
  // 都从 .env.app 里取完整的接口地址（命令行已经给了 VITE_API_BASE 时以命令行为准）
  if (process.env.UNI_PLATFORM === "app" && !process.env.VITE_API_BASE) {
    const appEnv = loadEnv("app", process.cwd(), "VITE_");
    if (appEnv.VITE_API_BASE) process.env.VITE_API_BASE = appEnv.VITE_API_BASE;
  }
  return {
    plugins: [uni()],
    server: {
      port: 5173,
      proxy: {
        "/api": {
          target: env.VITE_API_TARGET || "http://localhost:8081",
          changeOrigin: true,
        },
      },
    },
  };
});
