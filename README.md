# account (Account)

个人自用的本地 Android 账号、密码与两步验证管理器。数据全部保存在本机，不上传任何内容。

## 构建

```sh
./test.sh unit      # 本地单元测试
./build.sh debug    # debug APK 并安装到真机
```

签名凭据从 `keystore.properties` 读取（不提交仓库）；文件缺失时自动回退为未签名构建。

仓库自带预编译的 Rust KDF 库（`rust/kdf/prebuilt/jniLibs/`），平时构建不需要安装 Rust/NDK 工具链；仅当产物缺失时 Gradle 才会自动调用 cargo 补建。修改 `rust/kdf` 源码后，用下面命令刷新产物并连同源码一起提交：

```sh
./gradlew buildRustKdfArm64-v8a buildRustKdfHost -Paccount.rustRefresh
```
