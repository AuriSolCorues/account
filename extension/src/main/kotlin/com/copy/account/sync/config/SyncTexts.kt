package com.copy.account.sync.config

internal object SyncTexts {
    const val VERSION = 1

    val defaults: Map<String, String> = linkedMapOf(
        "page.title" to "云服务",
        "section.connection" to "网盘连接配置",
        "section.backup" to "密码文件云侧",
        "section.other" to "其他文件云侧",
        "action.save" to "保存并推送",
        "action.test" to "测试连接",
        "action.sync_bidirectional" to "⇄ 双向",
        "action.mirror_local_nc" to "⇩ 云端覆盖本地",
        "action.upload" to "↑ 上传",
        "action.download" to "↓ 下载",
        "action.mirror_remote" to "⇧ 覆盖云端",
        "action.mirror_local" to "⇩ 覆盖本地",
        "label.url" to "服务器地址（WebDAV URL）",
        "label.user" to "用户名",
        "label.password" to "应用密码",
        "label.keep_latest" to "本地保留份数",
        "hint.password_stored" to "已保存；留空则不修改",
        "hint.unconfigured" to "未配置：先填写网盘连接",
        "message.saved" to "已保存并推送到扩展模块",
        "message.test_ok" to "已连通",
        "message.test_fail_prefix" to "连接失败：",
        "help.text" to "【密码文件云侧】\n" +
                "⇄ 双向：新备份上传云端；下载云端最新 N 份；本地只保留最新 N 份（「本地保留份数」可设，默认 5）。\n" +
                "⇩ 云端覆盖本地：本地完全对齐云端，多余备份直接删除。\n" +
                "云端永久保留全部备份——任何操作都不会删除云端备份，本地旧备份删了随时可从云端重新下载。\n" +
                "\n【其他文件云侧】\n" +
                "↑ 上传 / ↓ 下载：只复制对方没有的或更新的文件，永不删除。\n" +
                "⇧ 覆盖云端：云端对齐本地，云端多余文件删除（删除前列清单确认）。\n" +
                "⇩ 覆盖本地：本地对齐云端，本地多余文件删除（删除前列清单确认）。\n" +
                "\n密码文件同名跳过（时间戳命名同名必同内容）；其他文件同名时新版本覆盖旧版本。\n" +
                "明文导出文件永不上云。"
    )

    fun toJson(): String = org.json.JSONObject(defaults).toString()
}
