# FretLogic 个人 Copilot 桥接

仅在本人电脑与受信任的 Android 设备上使用。手机通过 USB 将乐谱、提示词和续写所需的历史内容发送到电脑，由官方 SDK 调用已登录的 GitHub Copilot。遵守账户的组织策略与模型计费规则。电脑需在线。桥接不对局域网开放。

1. 安装 Node.js 22.12+、Android platform-tools 及 GitHub Copilot CLI。在电脑上通过 Copilot CLI 登录自己的账户。确保没有设置覆盖登录的 GitHub 或其他模型令牌。
2. 在密码管理器中生成至少 32 位的随机字母数字串，前面加上 GitHub 用户名与一个英文句点。每个账户使用独立的配对密钥，恢复任务时需要原密钥。不要输入 GitHub 令牌。
3. 在项目根目录用 Bash 运行以下命令，在提示时粘贴完整配对密钥。

```bash
cd scripts/copilot
npm ci --ignore-scripts
node --test bridge.test.mjs
adb reverse tcp:41739 tcp:41739
read -rsp 'Pairing key: ' FRETLOGIC_PAIRING_KEY
echo
export FRETLOGIC_PAIRING_KEY
node bridge.mjs
unset FRETLOGIC_PAIRING_KEY
```

4. 在 AI 设置的横向列表选择 GitHub Copilot，输入相同配对密钥，获取模型并保存。图片转谱需要支持视觉输入的模型。列表仅包含 SDK 标明来源为 Copilot 的模型。返回 403 时检查 CLI 登录账户与密钥前缀。
5. USB 断开后重新执行 adb reverse 命令，在手机上继续原任务。续写会消耗额度。完成后按 Ctrl+C 退出，再运行 `adb reverse --remove tcp:41739`。桥接在请求结束时尝试删除 SDK 会话，强制终止时电脑上可能留有会话数据。
