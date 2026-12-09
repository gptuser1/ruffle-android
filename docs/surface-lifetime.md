# Surface 生命周期兜底（搁置）

**状态**：WIP，未编译验证，未合并。基线 `6cbcd6d`（`base-0.261207`），只改 `src/lib.rs`。

## 现象

游戏内点击某个元素 → 系统弹出「打开浏览器」→ 忽略 → 返回后进程崩溃：

```
panicked at wgpu error: validation error
  in surface::configure
  invalid surface
```

堆栈约 25 层，底部是 `_rust_glue_entry` / `std::thread`。

## 已确认的事实

- 崩溃点是 `WgpuRenderBackend::recreate_surface_unsafe`：对一个已经销毁的 surface 调 `configure`，wgpu 直接校验失败。上游把返回值 `unwrap()` 了，于是 panic。
- **按 Home、切后台不会崩**：这类操作通常只是 Activity `onStop`，surface 还活着，`TerminateWindow` 未必发出；回来 `Resume` 时句柄仍然有效，recreate 成功。
- 点外链再回来能踩到，是因为系统可能把 `PlayerActivity` 挤到 destroy，或 surface 真的被销毁，而 `native_window` 里留下的还是死句柄；`Resume` 里只判断了宽高 > 0，没判断句柄是否还能用。
- **没有坐实**：没有拿到那次崩溃的 logcat，所以不能断言「外链是唯一触发路径」。本分支是防御性改动，不依赖这个因果判断。

## 上游的缺陷

| 位置 | 问题 |
|---|---|
| `InitWindow` | `native_window.expect(...)`；`window_handle().unwrap()` |
| `Resume` | `recreate_surface_unsafe(...).unwrap()`，失败即 abort |
| `TerminateWindow` | 只 `set_is_playing(false)`，不清 `native_window`，也不标记 surface 失效 |
| 渲染循环 | 不判断 surface 是否有效就 `player.render()` |
| `InputAvailable` | `native_window.as_ref().unwrap()` |

## 本分支做了什么

- 新增 `surface_ready` 标志，`TerminateWindow` 时清空 `native_window` 并置 false。
- `WindowResized` / `InputAvailable` / `InitWindow` 的 `expect` / `unwrap` 改成 `if let` / `let else`，并打日志。
- `recreate_surface_unsafe` 与 `for_window_unsafe` 的返回值改成 `match`，失败只记 `warn`，不 abort，渲染继续跳过。
- 渲染条件改为 `needs_redraw && surface_ready`。
- 注意：`window_handle()` 返回的是 `Result<WindowHandle, HandleError>`，不是 `Option`。上一版出包就是按 `Option` 写导致 3 处编译错误。

## 验证状态

- **未跑 CI**：上一轮 foxbuild 失败在 `window_handle()` 的类型上，本分支已按 `Result` 重写，但还没验证。
- **未真机验证**。
- 定位用的日志：`Could not recreate the surface`、`Could not recreate the surface on resume`、`Could not create the renderer`、`InitWindow without a native window`。

## 为什么搁置

外链已经在 `ci/offline-ux` 上就地拦掉（`navigate_to_website` 直接返回），播放器不再离开前台，最容易被踩到的入口先堵住了。剩下的是 Home / 分屏 / 来电 / 系统回收这类生命周期场景，改动落在 Rust 渲染主循环，必须有真机 + logcat 才敢合。

## 恢复步骤

1. 以当时的 `base-0.261207` 为基线，重放本分支的 `src/lib.rs`（只有这一个文件）。
2. `foxbuild` 出包，真机依次跑：点外链、Home、分屏、锁屏、系统回收后恢复。
3. `adb logcat | grep -E "surface|Could not"` 确认是否走进兜底分支。
4. 通过后再合并，并把这份文档删掉或改成正式说明。
