# plugins-src

App 内置（随包分发）的 idj1 插件源码。每个目录 = 一个插件：

```
plugins-src/<名字>/
├── manifest.json   # idj1 manifest（见 docs/plugins/SPEC_ZH.md）
└── main.js         # 唯一入口脚本（export default { home, category, search, detail, play }）
```

## 改完怎么出包

```sh
# 1. 静态检查：manifest 字段、禁用写法、能力函数、硬编码域名是否都在白名单里
python3 scripts/plugins/validate.py

# 2. 打包成 .idjplugin 并写进 APK 的 assets/plugins/（App 里显示为「推荐插件（App 内置）」）
python3 scripts/plugins/pack.py

# 3. 提交 assets 里的产物
git add android/app/src/main/assets/plugins
```

`pack.py` 会给每个文件算 `sha256-…` 写进 `manifest.integrity`，宿主安装时会校验。

## 已知约束（写源时最容易踩的）

- **HTTP 只有异步接口**：`await host.http.request({url, headers, timeout})`，返回
  `{status, url, headers, body}`；非 2xx 不抛错，自己判 `status`。
- **域名白名单是静态的**：`permissions.http` 里没列的域名运行期直接 `E_PERMISSION`；
  镜像域名要么全列进去，要么做成 `settings` 里的 select，只给白名单内的选项。
- **没有 eval / new Function / fetch / require / import**：解包用 `host.codec.unpackPacker`。
- **Cloudflare 站点**要 `permissions.cloudflare: true`，宿主会弹验证浏览器让用户过验证后重试。
- **成人站点**必须 `adult: true`，插件只在「片源管理」打开成人内容后才可见。

## 当前内置

| 插件 | 站点 | 说明 |
|---|---|---|
| `missav` | missav.live / .ws / missav123.com | 最新、分类、搜索、详情、取 HLS 直链 |
| `jable` | jable.tv | 热门、最新、分类、搜索、详情、取 HLS 直链 |

两个站点都有 Cloudflare 人机验证，且在中国大陆网络下不可直连，需要能正常访问站点的网络
（系统代理/全局代理）；App 内触发验证时会弹浏览器让用户手动点一次。
