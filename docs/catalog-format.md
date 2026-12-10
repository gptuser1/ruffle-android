# 游戏库索引格式

App 里的「游戏库」不是一个写死的列表，而是若干**索引文件**。内置一份（`app/src/main/assets/catalog.json`），用户可以在设置里添加更多来源，游戏库页面右上角切换。

只要你的索引能被 HTTPS 直接 GET 到，指向它就能用。

## 顶层结构

```json
{
  "version": 1,
  "updated": "2026-12-09",
  "source": "4399 legacy flash pages",
  "count": 2,
  "games": [
    {
      "id": "11350",
      "name": "开心鱼宝宝",
      "swf": "https://sda.4399.com/4399swf/upload_swf/ftp/20090310wen/6.swf",
      "cover": "https://imga999.5054399.com/upload_pic/2010/3/31/4399_15204999778.jpg",
      "category": "益智",
      "page": "https://www.4399.com/flash/11350.htm"
    },
    {
      "id": "1602",
      "name": "黄金矿工",
      "swf": "https://sda.4399.com/4399swf/upload_swf/ftp5/haibo/20110624/2/mainload.swf",
      "category": "益智",
      "page": "https://www.4399.com/flash/1602_2.htm"
    }
  ]
}
```

`version` / `updated` / `source` / `count` 目前只做展示和排错，解析器真正读的是 `games`。

## 字段

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | 是 | 全局唯一的字符串。列表的 key、去重、已安装判断都用它。自建库用你自己的编号即可 |
| `name` | 是 | 卡片上显示的名称。为空时显示「游戏」 |
| `swf` | 是 | SWF 的**绝对地址**，必须以 `http://` 或 `https://` 开头。下载后校验文件头必须是 `FWS` / `CWS` / `ZWS`，不是 SWF 就报错不入库 |
| `cover` | 否 | 封面图绝对地址。抓不到或留空时，卡片显示名称首字 |
| `category` | 否 | 分类名，游戏库顶部按它生成筛选条。留空则该游戏只在「全部」里出现 |
| `page` | 否 | 游戏原页面地址。下载时作为 `Referer` 发送，很多老站靠它防盗链 |
| `remotes` | 否 | 运行期依赖列表，见「远程依赖」一节 |

## 远程依赖

有些加载器不把资源放成同目录文件，而是运行时按**绝对地址**去取。典型例子是 4399 的广告壳：
swf 第一帧把 `http://cdn.comment.4399pk.com/control/ad_as2.swf` 载进来，等它的回调才开始游戏。
断网时这个请求永远没有回答，游戏就停在「4399 游戏加载中」。

App 的处理分两层：

1. 下载时自动扫描主 swf 字符串表里的绝对 `.swf` 地址，逐个下到 `games/<id>/remotes/`。
2. 索引里可以用 `remotes` 显式声明扫描抓不到的地址（运行时拼出来的那种）：

```json
{
  "id": "110116",
  "swf": "https://sda.4399.com/4399swf/upload_swf/ftp9/honghao/20130206/13.swf",
  "remotes": [
    { "url": "http://cdn.comment.4399pk.com/control/ad_as2.swf", "file": "ad_as2.swf" }
  ]
}
```

`url` 必填，必须是 `http://` 或 `https://`；`file` 是落盘文件名，缺省取 URL 最后一段，重名会自动加 URL 哈希前缀。

落盘后写进 `games/<id>/remotes.txt`，一行 `url<TAB>相对路径`，下不到的写成 `-`：

```
http://cdn.comment.4399pk.com/control/ad_as2.swf	remotes/ad_as2.swf
```

原生 navigator 读这张表：命中就返回本地文件，**不联网**。从 `file://` 打开的游戏一律离线——
没镜像到的 `http(s)` 请求直接失败，所以行为在有无网络时一致，也不会把广告请求发出去。

单个远程依赖上限 4 个、每个 8MB；超出的不下载，配置页会显示「缺少 N 个」。

## 多文件游戏

有些游戏的主 SWF 只是加载器，运行时才去 `loadMovie("game.swf")` 取同目录的资源。

App 的处理：下载主文件后，扫描它字符串表里的 `.swf` 引用（`CWS` 会先解压），逐个按**相对地址**从同一个目录下载，存到游戏包里；扫不到时再探测 `game.swf`、`as3.swf`、`loader.swf` 等常见名（最多 8 个，单个不超过 32MB）。

所以自建库只要满足一点：**依赖文件和主文件放在同一个目录**，相对引用能拼出正确地址。跨目录、跨域名的依赖不会被跟随。

## 托管

- 任意静态托管都行：对象存储、GitHub Pages、`raw.githubusercontent.com`、自建 nginx
- 必须是 HTTPS（下载走系统默认 TLS，不做明文降级）
- 建议 `Content-Type: application/json; charset=utf-8`，UTF-8 无 BOM
- 不需要 CORS 头，App 用的是原生 HTTP 客户端
- 文件几 MB 无所谓，解析在后台线程

## 在 App 里接入

1. 设置 → 游戏库来源 → 添加来源，填名称和索引地址
2. 设置里点该来源把它设为默认，或直接在游戏库右上角切换
3. 游戏库右上角「刷新」会重新拉取并缓存；缓存按来源地址分别存放，可在设置里清理

## 校验

拉下来先在本地验一遍再上线：

```bash
python3 - <<'PY'
import json
d = json.load(open("catalog.json", encoding="utf-8"))
assert isinstance(d.get("games"), list) and d["games"], "games 不能为空"
ids = set()
for g in d["games"]:
    for k in ("id", "name", "swf"):
        assert g.get(k), f"缺少 {k}: {g}"
    assert g["swf"].startswith(("http://", "https://")), g["swf"]
    assert g["id"] not in ids, f"id 重复: {g['id']}"
    ids.add(g["id"])
print(len(ids), "entries ok")
PY
```
