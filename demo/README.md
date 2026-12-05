# 展示运行脚本

最终用户请看[下载与使用说明](../docs/demo-usage.md)，下载GitHub Release里的智慧影院展示版ZIP。仓库Source code ZIP不是直接运行包。

- `start-showcase.ps1`：发行包中命名为`start-demo.ps1`，首次生成本机凭据、初始化演示排期、等待Compose健康。
- `stop-showcase.ps1`：发行包中命名为`stop-demo.ps1`，仅停止自己的Compose项目，保留卷。
- `catalog.json`：课程演示电影目录，海报位于frontend/static/posters/real。
- `tests/startup-tests.ps1`：Windows PowerShell5.1隔离回归，Mock Docker/HTTP，验证端口、项目名和停止失败处理，不触碰真实容器。

脚本需要发行包根目录的compose.yaml、Dockerfile、services、web、database及monitoring。开发者从源码构建时使用deploy/start.ps1，详见deploy/README.md。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\demo\tests\startup-tests.ps1
```
