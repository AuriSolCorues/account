# account (Account)

个人自用的本地 Android 账号、密码与两步验证管理器。数据全部保存在本机，不上传任何内容。

## 构建

```sh
./test.sh unit      # 本地单元测试
./build.sh debug    # debug APK 并安装到真机
```

签名凭据从 `keystore.properties` 读取（不提交仓库）；文件缺失时自动回退为未签名构建。
