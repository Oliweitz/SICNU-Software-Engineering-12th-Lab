# JMeter 核心链路冒烟脚本

`ai-trial-smoke.jmx` 按顺序验证：**图形验证码 → 登录 → 任务列表 → 提交试讲 → 查看报告**，共 5 个取样器，均带 HTTP 200 断言。登录后通过 JSON 提取器自动传递 `token` / `taskId` / `trialId`。

## 运行

1. 安装 Apache JMeter 5.6+（需 JDK 17+）。
2. 启动后端（dev profile，默认 `http://localhost:8080`），确认库中至少有一条任务（演示数据「《分数的初步认识》无生试讲」即可），且登录账号是该任务所属班级的学生。
3. 命令行执行（Windows 下 `bin\jmeter.bat`）：

```bash
jmeter -n -t jmeter/ai-trial-smoke.jmx -l jmeter/result.jtl \
  -JbaseUrl=http://localhost:8080 -Jusername=student -Jpassword=student123
```

- `-J` 参数对应脚本里的 `__P(baseUrl|username|password, ...)`；不传则使用默认值（默认 `student/student123`）。
- **提交试讲要求账号属于任务所在班级**，`admin` 不在演示班级中会返回 1003，因此默认使用 `student`；脚本会从任务列表中选择第一条尚未提交的任务（`myTrialId == null`）。若该学生所有任务都已提交，请先新建/发布一个任务。
- 脚本依赖 dev 环境 `/api/v1/auth/captcha` 回显的 `debugCode` 自动填验证码；**非 dev 环境**需改用界面运行并手工填写验证码，或改用 Postman 集合。
- 结果文件 `jmeter/result.jtl` 可用 `jmeter -g jmeter/result.jtl -o jmeter/report` 生成 HTML 报告（生成物不要提交）。
- 提交试讲会真实写入一条试讲与报告数据，仅用于 dev/演示库。

## 图形界面（可选）

`jmeter -t jmeter/ai-trial-smoke.jmx` 打开后，可点击绿色运行按钮并在 **Summary Report** 中查看每个请求的成功与否。
