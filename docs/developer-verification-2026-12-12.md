# 开发安装包的应用验证材料（2026-12-12）

**仅供官方平台应用验证上传，不能当安装包安装。**

手机目前显示 OPPO 安装引导页 `com.oplus.appdetail.InstallGuideActivity`，提示开发者身份未验证。当前没有已实名开发者账号；已取消本轮手机安装。

官方流程入口：[OPPO 开发者应用验证指南](https://open.oppomobile.com/documentation/page/info?id=13895)。下一步由用户本人注册并完成实名认证，再按平台流程分别上传对应包名的同签名空包。本次没有自动注册、上传、提交身份信息或继续尝试安装。

| 包名 | 当前用途 | 空包文件 |
| --- | --- | --- |
| `com.hemanager.mobile.qa` | QA 开发应用 | `com.hemanager.mobile.qa-adv-verification.apk` |
| `com.hemanager.mobile.uitest` | 隔离 UI 测试应用 | `com.hemanager.mobile.uitest-adv-verification.apk` |
| `com.hemanager.mobile.uitest.test` | 隔离测试的 instrumentation 安装包 | `com.hemanager.mobile.uitest.test-adv-verification.apk` |

材料目录：`app/build/outputs/apk/adv-verification/`，已由现有 `app/build/` 规则忽略，不提交二进制。

三个空包使用现有本机 Android debug 证书。公钥证书 SHA-256 为：

```text
91958bd2dff6249c78748bbe00f257149f65de2dea425a4b598bff5531d2205c
```

空包标记 `hasCode=false`、`versionCode=0`、目标 SDK 35，名称为 `HE Manager verification`。没有代码、权限、组件、源码或私钥副本，不能替代 HE Manager 应用。现有开发签名、正式源码和 Gradle 配置均未更改。

可用现有 SDK/JDK 和 debug keystore 重新生成：

```powershell
.\tests\build_adv_verification.ps1 -SdkRoot 'D:\Android\Sdk'
```

脚本使用 SDK 35 的 `android.jar` 与 `aapt2 link`，执行 16KB ZIP 对齐、现有 debug key 签名、签名验证、包名与空包内容检查。证书指纹不匹配即失败；不会生成新密钥或复制私钥，也不调用 Gradle 或 ADB。`-KeyStore`、`-JavaHome` 和 `-BuildToolsVersion` 可指定本机现有工具路径。

目录内 `verification-packages.json` 记录各 APK 文件名、SHA-256、证书指纹和 aapt 检查结果；`README.md` 标明仅供验证上传。
