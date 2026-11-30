# 提交流程

每人从最新main建立自己的功能分支。成员1用feat/member1-frontend；2用feat/member2-security；3用feat/member3-schedule；4用feat/member4-orders；5用feat/member5-checkin；6用feat/member6-deploy。

完成一个可检查的小修改后提交并push，在GitHub点Compare & pull request，目标main。说明改了什么、如何验证、接口/配置变化。成员六组织审核与合并；公共安全变更请成员二检查。合并后更新本地主分支，再开始下一项任务。

不要force push共享分支，不把密码、token、完整日志或缓存提交。跨成员接口先在PR里写清约定；已有实现的代码变更与对应测试同步。不要通过覆盖整个项目ZIP来更新他人的代码。
