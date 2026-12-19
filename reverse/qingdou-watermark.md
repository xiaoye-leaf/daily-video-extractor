# 轻抖小程序「去水印」逻辑逆向

对象：微信小程序 **轻抖**（appid `wx5cf1d69052d02249`，本地版本 118），只分析「去水印」这一条链路。
取证环境：微信 4.x（xwechat / radium）在本机的缓存，路径
`%APPDATA%\Tencent\xwechat\radium\users\<wxid>\applet\packages\<appid>\<ver>\*.wxapkg`。

## 1. 小程序包解密（V1MMWX）

微信 4.x 的 wxapkg 以 `V1MMWX` 开头，其后整段是 **单字节异或**，密钥取自 appid：

```python
key = ord(appid[-2])          # wx5cf1d69052d02249 -> ord('4') = 0x34
plain = bytes(b ^ key for b in data[6:])
```

> 网上常见的 V1MMWX 脚本（AES-1024 头 + xor）适用于更早的微信版本；4.x 这一版整文件只有一个字节异或，
> 密钥就是 appid 倒数第二个字符的 ASCII。用 `0x34` 解 `wx5cf1d69052d02249` 立刻能看到 `/images/navbar/waterMark.png`。

解密后的容器结构（实测）：

```
offset 1024:  [flag:1][count:1]
              重复 count 次: [nameLen:4 BE][name][offset:4 BE][size:4 BE]
数据区:        plain[offset+1 : offset+1+size]   # 每个文件前多 1 字节类型标记
```

`tools/wxapkg_extract.py` 就是这套解析器（自带索引裁剪，索引条数不依赖头部计数）。
本机 `__APP__.wxapkg` 解出 313 个文件，含 `app-service.js`（1.5 MB，全部业务代码）。

## 2. 「去水印」页面链路

`pages/waterMark/waterMark.js` 本体很薄，只做三件事：拉工具页 banner、收输入框链接、跳分包：

```js
handleDialogShow(e){ ... this.setData({url:a}, function(){ t.handleWaterMask() }) }
handleWaterMask: function(){
  var e = this.data.url;
  if(!e) return toast("未找到视频链接，请重新输入完整链接后再试~");
  setStorageSync("waterMarkObj", { url: e });
  navigateTo({ url: "/pages/waterMarkNew/waterMarkNew" });   // 真正的解析在分包里
}
```

关键点：**小程序自己不做任何去水印运算**，它把链接丢给自家服务端。
分包 `pages/waterMarkNew/` 未在缓存里（本地只有 `__APP__.wxapkg`，分包要进过页面才下载），
但它要调用的接口从主包代码里能定位到：

```js
// utils/request2.js —— 所有业务请求的封装
var y = wx.request({
  url: e.includes("https://") ? e : base.v1 + e,
  data: {...t, _platform: "miniapp", token: getStorageSync("token")||"", miniSource: 6},
  method: c,
  header: {
    "content-type": k,
    Authorization: getStorageSync("token")||"",
    "mini-version": getApp().globalData.version,
    "platform-type": "mini_data"
  }
});
```

后端地址（`conf/url.js`，`t="online"` 走线上）：

```js
online: { v1: "https://api.qingdou.vip", v2: "https://gateway.aipie.top", h5: "https://h5.qingdou.vip" }
```

解析接口（`request2.js` 的违规词豁免白名单里带出来的，说明它是接收用户文本的接口）：

```
POST https://api.qingdou.vip/miniApp/video_extract/indexV2
body: { url: "<粘贴的分享链接>", _platform: "miniapp", token: "<token>", miniSource: 6 }
```

实测（不带 token）：

```
POST /miniApp/video_extract/indexV2  ->  {"status":{"code":1002,"msg":"请先登录"},"result":null}
```

即接口存在、必须登录态。登录换 token 的链路：

```
wx.login() -> code
POST /api/v1/miniapp/user/getPassToken   { appId: <appid>, code }
```

另外有个可选签名器 `utils/createCheckSign.js`（部分接口会带 `s`）：

```js
// 参数按 key 排序、拼接值、转小写后 md5，再拼固定盐再 md5
var n = md5(concat(sortedValues).toLowerCase());
var s = md5(platformType + version + "353790d1f13673bb21530571b3805e20" + n);
// 结果塞回参数 s，和 t / _platform / miniSource 一起提交
```

业务码约定：`1001` 成功、`1002` 需要登录（自动 wxLogin 重试）、`4004` 跳 404、`9527` 停机页、
`21001` 违规词、`4001` 且文案含“视频超过” → 弹会员升级、`4005/5e4/403e3` 直接抛给业务层。

## 3. 它到底怎么“去水印”

客户端拿到的 `result` 就是服务端挖好的无水印直链，客户端只负责：

1. `wx.downloadFile` 下载（这一步不吃 403，因为带上了服务端给的地址）
2. `wx.saveVideoToPhotosAlbum` 存相册
3. 图集作品就是多张图依次存

服务端那边做的是抖音/CDN 侧的活：解析分享链接 → 取 `aweme_id` → 调抖音接口拿 `play_addr` →
把 `playwm`（带水印）换成 `play`（无水印）→ 回给客户端。这套逻辑不需要客户端参与，
所以小程序包体很小、也没有任何加密算法。

## 4. 自己复刻（不依赖它的 token）

`tools/dewatermark.py` 用公开接口复刻同一件事：

```bash
python tools/dewatermark.py "https://v.douyin.com/xxxxx/"
python tools/dewatermark.py "BV1uv411q7Mv"
python tools/dewatermark.py "https://www.kuaishou.com/short-video/3x..."
```

输出无水印直链（抖音默认带 `playwm→play` 改写；B站走 `view` + `playurl`；快手读页面 Apollo 数据）。

## 5. 还没拿到的部分

`pages/waterMarkNew/waterMarkNew.js` 在分包里，本机没缓存 → **请求体字段名（除 `url`）与返回结构只能从接口探测推断**。
要补齐只需一步：在手机上把任意一条抖音分享链接粘进去点一次「去水印」，分包就会落到
`applet\packages\wx5cf1d69052d02249\118\` 下，再跑一次 `tools/wxapkg_extract.py` 即可看到完整请求参数与返回解析。

## 6. 实测记录

`tools/dewatermark.py` 三条链路都跑通了（2026-12-19）：

| 平台 | 输入 | 结果 |
| --- | --- | --- |
| B站 | `BV1uv411q7Mv` | 拿到 `upos-sz-estgoss.bilivideo.com/.../214334689-1-16.mp4?...` 直链 |
| 抖音（视频） | `/video/7696845209094692731` | `aweme/v1/play/?video_id=v1e00fgi00...` |
| 抖音（图文） | `/video/7697648589052403162` | 4 张 `douyinpic.com` 原图 + `play_addr` |

无水印直链的实际行为（curl 复现）：

```
GET https://aweme.snssdk.com/aweme/v1/play/?video_id=v1e00fgi0000db8avivog65qt505m5k0&ratio=720p&line=0
  -> 302  https://v26-cold.douyinvod.com/.../video/tos/cn/...
  -> 206  content-type: video/mp4   文件头 00 00 00 20 66 74 79 70 69 73 6f 6d (ftyp isom)
```

也就是说：**“去水印”= 拿 play 地址（而不是 playwm）**，再跟随一次 302 就是干净的 MP4。
轻抖服务端做的正是这一步，客户端只负责下载和存相册。

## 7. 文件清单

```
tools/wxapkg_extract.py   微信 4.x 小程序包解密 + 解包（V1MMWX）
tools/dewatermark.py      同功能本地实现：抖音 / 快手 / B站 直链解析
reverse/qingdou-watermark.md  本文
```