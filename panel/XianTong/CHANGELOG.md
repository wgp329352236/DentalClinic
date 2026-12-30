# 变更日志

本文件按日期倒序记录 XianTong 项目的代码改动，每条包含：改了什么、为什么改、影响范围。

## 2026-12-30

### 小程序按钮样式修复：修正加载禁用态配色与按钮宽度覆盖（小程序）

- **改了什么**：
  1. 首页「微信登录」按钮补充 `button.guest-login-btn[disabled]` 样式，加载中保持白色文字、半透明背景与描边；编辑资料「保存」按钮新增 `save-btn` 类及 `button.save-btn[disabled]` 样式，提交中保持白色文字与蓝色渐变，两者加载态通过 `opacity: 0.8` 表达，不再被 style v2 默认 disabled 样式覆盖成白底灰字/灰黑字。
  2. 退出登录 `.logout-btn`、活动与个人中心重试 `.retry-btn`、积分「加载更多」`.load-more-btn`、积分空态 `.empty-action` 宽度规则改为 `button.类名` 并加 `!important`，恢复 `100%`、`240rpx`、`220rpx`、`250rpx` 设定宽度，避免被原生 `button:not([size="mini"])` 默认 184px 覆盖。
  3. 活动页底部「立即预约」`.book-btn` 与编辑资料「保存」`.save-btn` 改为 `width: 100% !important` 通栏宽度，与其它主按钮保持一致。
- **原因**：`app.json` 使用 `style: v2`，原生按钮默认 184px 宽度与 disabled 颜色/背景优先级高于单类选择器；实际测试发现加载态「微信登录」变白底灰字、「保存中...」灰黑字低对比，退出登录/重试/加载更多/积分空态按钮宽度不符合设计。
- **影响范围**：小程序 `pages/index/index.scss`、`pages/profile-edit/profile-edit.wxml`、`pages/profile-edit/profile-edit.scss`、`pages/profile/profile.scss`、`pages/activity/activity.scss`、`pages/points/points.scss`。已通过微信开发者工具模拟器（iPhone 14/15 Pro Max、iPhone 12/13 mini、Pixel 9）复测各按钮正常/加载/错误态样式与居中；未部署。

## 2026-12-28

### 消费记录页客户搜索改为关键词检索，支持姓名/手机号/客户ID（Base + 管理端）

- **改了什么**：
  1. 管理端消费记录页「客户ID」输入框改为「客户」单输入框（placeholder：姓名/手机号/客户ID），查询参数由 `userId` 改为 `keyword`。
  2. 后端 `GET /api/admin/consumptions` 新增 `keyword` 参数，复用 `findUserIdsByKeyword`：姓名/昵称忽略大小写模糊匹配、完整 11 位手机号走盲索引精确匹配、纯数字兼容客户ID精确匹配；`userId` 参数保留给看板下钻等内部调用，门店权限过滤不变。
- **原因**：消费记录页原先只能按客户ID精确查询，运营无法按客户姓名或手机号检索。
- **影响范围**：后端 `ConsumptionAdminService.kt`、`ConsumptionRoutes.kt`；管理端 `views/consumption/index.vue`。后端编译与管理端类型检查通过；未部署。

### 推荐关系与推荐奖励记录搜索改为按推荐人姓名/手机号/推荐码筛选（Base + 管理端）

- **改了什么**：
  1. 管理端推荐关系页与奖励记录页的「推荐人ID」输入框改为「推荐人」单输入框（placeholder：姓名/手机号/推荐码），查询参数由 `referrerId` 改为 `keyword`。
  2. 后端 `GET /api/admin/referrals/relations` 与 `GET /api/admin/referrals/rewards` 移除 `referrerId` 参数，新增 `keyword` 参数：推荐人昵称/真实姓名模糊匹配（忽略大小写）、完整 11 位手机号走盲索引精确匹配、推荐码 `referral_code` 忽略大小写模糊包含匹配；门店权限范围过滤保持不变。
- **原因**：运营查询推荐关系与奖励记录时通常只知道推荐人姓名、手机号或推荐码，原仅支持按数字 ID 精确查询不直观。
- **影响范围**：后端 `AdminReferralService.kt`、`ReferralRoutes.kt`；管理端 `views/referral/index.vue`、`views/referral/reward.vue`。后端编译与管理端类型检查通过；未部署。

## 2026-12-27

### 预约挂号/首页门诊列表排版放宽，定位缓存消除列表二次刷新（小程序）

- **改了什么**：
  1. 预约挂号页与首页门诊列表项放宽排版：item 上下内边距 12/10→22/20rpx，名称/地址/营业日行高 1.15→1.3~1.45、行间距 10→12rpx，右侧距离与营业状态间距 6→10rpx，缩略图 140×100→152×136rpx 并与文字区最小高度对齐。
  2. `utils/util.ts` 新增定位缓存 `getCachedLocation()`（内存 + storage `cachedLocation`，有效期 10 分钟，坐标非法视为无效），`getCurrentLocation()` 定位成功后写入缓存。
  3. 预约页 `loadClinics()` 有有效缓存时首帧直接按距离一次性渲染，不再先默认顺序再重排；无缓存时定位返回后经 `applyClinics()` 补距离，`isSameClinics()` 在顺序、距离、营业状态、营业时间、营业日均未变化时跳过 `setData`。
- **原因**：门诊项三行文字间距过小显得紧凑；重新进入页面时两段式 `setData` 导致列表先按默认顺序渲染、定位返回后又整体重排重绘。
- **影响范围**：小程序 `pages/appointment/appointment.scss`、`pages/appointment/appointment.ts`、`pages/index/index.scss`、`utils/util.ts`。小程序类型检查通过；未部署。

### 编辑资料页手机号去掉微信同步、出生日期去掉箭头，服务端显式校验手机号唯一（Base + 小程序）

- **改了什么**：
  1. 小程序编辑资料页移除手机号行的「微信同步」按钮及 `onReauthorizePhone` 授权逻辑，同步清理相关样式与提示文案；服务端未存手机号时仍用微信授权手机号预填输入框。
  2. 小程序编辑资料页出生日期行移除右侧 `›` 箭头及对应样式。
  3. 后端 `UserProfileService.updateProfile` 在写入前按盲索引（兼容历史明文列）显式校验手机号是否已被其他用户占用，冲突返回新增的 `ProfileUpdateResult.Conflict`，路由层映射为 `code=409`「该手机号已被其他账号使用」；`cuser_uk_phone_hash` 唯一约束继续作为并发写入兜底。
- **原因**：编辑资料页不再需要微信手机号同步入口；手机号唯一性除数据库约束兜底外，需要显式业务校验以避免索引缺失时放过重复号码；出生日期行箭头无实际作用。
- **影响范围**：小程序 `pages/profile-edit/*`；后端 `UserProfileService.kt`、`UserProfileRoutes.kt`。后端编译与小程序类型检查均通过；未部署。

### 支付流程简化：管理端直接充值、消费录入即结算，小程序仅展示记录（Base + 管理端 + 小程序）

- **改了什么**：
  1. 后端新增 `POST /api/admin/recharge-records`（复用 `recharge:list` 权限）：校验门店权限、门店营业状态、客户状态与线下收款方式（cash/wechat/alipay/bank/other），按启用档位自动计算赠送金额，复用 C 端充值入账链路（钱包本金/赠送、资金流水、充值积分、客户-门店关系、到账通知）并直接置为 `success`，充值金额 1~100000 元、最多两位小数，钱包流水记录操作人。
  2. 后端消费录入 `POST /api/admin/consumptions` 改为录入即结算：优先扣钱包余额，不足部分视为门店线下已收，`paymentStatus` 固定为 `success` 并立即发放积分、升级、推荐奖励、完成预约，不再产生待支付尾款与待支付通知；旧微信支付/待支付接口保留兼容。
  3. 后端启动时幂等批量补结算存量 `paymentStatus=pending` 的消费单（`ConsumptionAdminService.settleLegacyPendingConsumptions`），单笔异常仅记日志不阻断其余单据。
  4. 管理端充值流水页新增「充值」按钮与充值弹窗（客户、门店、金额、线下支付方式），支付方式列改为中文映射；消费相关页面「微信支付」文案改为「线下支付」，录入消费帮助文案同步更新。
  5. 小程序删除充值页及首页/「我的」/钱包页充值入口；钱包页移除待支付页签、待支付横幅、微信支付调起与轮询逻辑，仅保留余额概览、充值记录、消费记录，消费记录不再显示尾款待支付标记；钱包页头部卡片高度、渐变与字号对齐个人中心头部，概览项与记录列表字号、间距同步收紧。
- **原因**：原充值需小程序发起微信支付、余额不足消费需小程序确认尾款，支付链路依赖用户端操作，门店收银流程复杂。
- **影响范围**：后端 `RechargeService.kt`、`MembershipAdminService.kt`、`MembershipAdminRoutes.kt`、`ConsumptionAdminService.kt`、`AdminModule.kt` 及对应 DTO；管理端 `api/recharge.ts`、`views/recharge/*`、`views/consumption/*`；小程序 `app.json`、`pages/index`、`pages/profile`、`pages/wallet`、`types/index.ts`，删除 `pages/recharge`。旧接口 `/api/v1/recharge/*`、`/api/v1/consumption/pay/*` 与小程序 `utils/api.ts` 相关方法保留未删除。后端编译、管理端类型检查、小程序类型检查均通过；未部署。

## 2026-12-25

### 科室管理、排班管理改为按门诊主从分栏（Base + 管理端）

- **改了什么**：
  1. 管理端新增共享组件 `components/clinic-sidebar.vue`（左侧门诊列表 + 各门诊数量角标），科室管理与排班管理页面共用。
  2. 科室管理页改为左侧门诊列表、右侧该门诊科室表格：默认选中第一个可见门诊，表格标题为「门诊名 · 科室列表」，去掉原「所属门诊」列与筛选表单；「新建科室」自动带入当前门诊，弹窗内「所属门诊」在新建时展示并禁用，编辑时仍可调整。
  3. 排班管理页同样改为左侧门诊列表、右侧该门诊的医生排班折叠面板：按医生归属门诊过滤，左侧显示各门诊在职医生数，右侧搜索/刷新/全部展开/新建排班均作用于当前门诊，切换门诊自动收起展开项；排班弹窗医生下拉选项收敛为当前门诊医生。
  4. 后端 `DoctorScheduleOverview` 新增 `clinicIds` 字段（含默认值），`ScheduleService.listScheduleOverview` 输出医生归属门诊 ID，沿用既有门店权限范围。
- **原因**：科室与排班原先平铺展示，看不出门诊与科室/医生的层级归属，新建时还需手动选择门诊，容易选错。
- **影响范围**：`BusinessResponse.kt`、`BusinessServices.kt`、`views/department/*`、`views/schedule/*`、新增 `components/clinic-sidebar.vue`；后端编译与管理端类型检查通过，本地已重启后端并验证 `/api/admin/schedules/overview` 返回 `clinicIds`；原 `/departments`、`/doctors` 接口行为不变。

### 客户标签弹窗增加推荐标签快选，颜色选项改为中文展示（Base + 管理端）

- **改了什么**：
  1. 管理端客户标签新建/编辑弹窗在标签名下方展示 8 个推荐标签（高价值客户、种植意向、正畸意向、洁牙保健、儿童口腔、复诊待回访、价格敏感、流失风险），点击即填入标签名、对应颜色与备注。
  2. 颜色选项与标签管理页「颜色标识」列由英文键改为中文名称（蓝色/绿色/橙色/红色/紫色/青色/金色/洋红），存库仍保留 antd 预设色英文键，历史数据无需迁移；颜色映射与选项集中在 `api/customerTag.ts` 供两处复用。
  3. 后端 `DataSeedService.seedCustomerTags` 启动时按标签名幂等写入上述 8 个默认标签，已存在的同名标签跳过，不覆盖管理端改过的颜色与备注。
- **原因**：标签名与颜色原只有英文 placeholder 与英文下拉值，运营新建标签成本高且不直观。
- **影响范围**：仅客户标签相关（`api/customerTag.ts`、`views/customer/tag-modal.vue`、`views/customer/tags.vue`、`DataSeedService.kt`）；后端编译与管理端类型检查通过；默认标签清单前后端各存一份，需保持同步。

## 2026-12-23

### 系统配置页去除表格固定高度，描述列悬停显示全文（管理端）

- **改了什么**：系统配置表格移除 `:scroll="{ y: 500 }"` 固定高度，配置项随数据全部展开、由页面整体滚动；描述列改用 Tooltip 在悬停时显示完整文案（列内保持单行省略）。
- **原因**：固定 500px 高度让 14 条配置默认只显示约 10 条、其余被截在表格内部滚动区且无滚动提示，页面下方却有大片空白，容易误以为配置没显示全。
- **影响范围**：仅管理端系统配置页（`views/system/config/index.vue`）；类型检查通过，浏览器验证 14 行全部可见、无内部滚动裁剪，描述悬停 tooltip 正常。

### 排班管理按医生折叠展示并显示医生信息（Base + 管理端）

- **改了什么**：
  1. 后端新增 `DoctorScheduleOverview` 与 `GET /api/admin/schedules/overview`：按当前账号门店范围一次返回全部在职医生（含无排班医生）及其排班，取值沿用医生的门店数据隔离规则；把范围内医生查询抽为 `queryDoctorsInScope` 供医生列表与排班总览复用，排班行映射抽为 `ResultRow.toScheduleResponse()`。
  2. 管理端排班页由「先选医生再平铺表格」改为医生折叠面板：面板标题展示头像、姓名、职称、擅长与排班条数标签（无排班显示「暂无排班」）；默认全部折叠，展开后为该医生的排班表格（编辑/删除/为该医生新建排班）。
  3. 顶部工具栏支持按医生姓名/擅长搜索、刷新、全部展开/全部折叠及新建排班；新增/编辑/删除后自动刷新总览。
- **原因**：原页面必须先在下拉里选医生才能看排班，列表不展示医生信息，也无法一次浏览多位医生的排班。
- **影响范围**：新增一个只读查询接口，原 `/schedules` 接口不变；管理端排班页重写（不再使用 vxe-grid，改用 ant-design-vue Collapse + Table）；后端编译与管理端类型检查通过，接口返回 11 位医生及各自排班，浏览器验证折叠/展开与表格数据一致。

### 排班支持星期多选与时间段一体化选择（Base + 管理端）

- **改了什么**：
  1. 后端新增 `ScheduleBatchRequest` 与 `POST /api/admin/schedules/batch`：一次事务为多个星期写入同一时间段，任一天与已有排班冲突则整体回滚，冲突信息带星期（如「周二 与已有排班冲突：09:00-12:00」）。
  2. 管理端排班弹窗「星期」改为多选（周一/三/五…）；「开始时间」「结束时间」两个独立 TimePicker 合并为一个时间段选择器（`TimePicker.RangePicker`，5 分钟步长），保留原时间值格式 `HH:mm`。
  3. 选择时段后实时显示「共 X 分钟，按每 N 分钟一个时段计算，可排 M 个时段」；提交前校验结束时间晚于开始时间。
  4. 编辑已有排班时星期仍为单选，避免一次编辑牵动多条记录；新建时按选中星期批量生成。
- **原因**：原来一周排班需重复新建 5 次，且起止时间分开选容易选错先后顺序。
- **影响范围**：新增 `TimeRangePicker` 到管理端表单组件注册表并纳入统一 100% 宽度；旧排班数据与列表展示不变；后端编译与管理端类型检查通过，接口与浏览器均验证。

## 2026-12-22

### 修复审计日志详情长文本撑破弹窗（管理端）

- **原因**：`Descriptions` 单元格默认不折断无空格长串，User-Agent 与 JSON 里 JWT token 会把表格撑出弹窗造成页面横向爆框；请求参数 `<pre>` 也默认不换行。
- **改动**：`views/system/audit/detail-modal.vue` 增加 scoped 样式——`.ant-descriptions-item-content` 设 `word-break: break-all; overflow-wrap: anywhere`，`<pre>` 设 `white-space: pre-wrap; word-break: break-all`，保留参数区最大高度纵向滚动。
- **验证**：管理端类型检查通过；本地实测 UA 折为 3 行、JSON 长 token 在块内换行，弹窗 `scrollWidth = clientWidth = 638`，无横向溢出。

## 2026-12-15

### 统一管理端新增/编辑表单宽度并清理冗余样式（管理端）

- **改了什么**：
  1. 新增统一表单入口 `useAdminForm`（`adapter/form.ts`），集中设置 `labelWidth: 130`，并自动给 Input、Select、ApiSelect、InputNumber、DatePicker 等控件补 `width: 100%`；Switch、Checkbox、Upload 等固定尺寸控件不注入。
  2. `bootstrap.ts` 通过 `setDefaultModalProps({ class: 'w-[640px]' })` 统一弹窗宽度；删除「定向发放优惠券」560px、「客户资料」600px、「自动发券规则」600px 三处硬编码宽度；「结算明细」显式 520px，二维码类保持 384px，扫码核销保持 520px。
  3. 28 个新增/编辑弹窗由 `useVbenForm` 切换为 `useAdminForm`，删除 103 处字段级 `style: 'width: 100%'`，并移除「自动发券规则」「新增客户」两处独立的 `commonConfig` 覆盖，改为跟随统一值。
  4. 顺带修复这些文件首次被 ESLint 覆盖时命中的存量风格问题（数字分隔符、嵌套三元括号、`import type` 排序、无用初始赋值），均为非功能改动。
- **原因**：表单宽度此前由三处各自决定——弹窗默认值（520px）、部分弹窗硬编码（560/600px）、字段级 `style`（大量漏写），导致不同页面表单弹窗宽度不一致、同一弹窗内下拉框与输入框右边缘错位。
- **影响范围**：仅管理端表单渲染层，不涉及接口、校验规则或数据结构；列表页查询表单仍使用 `useVbenForm`，其字段级宽度配置保留不变；后续新增表单只需使用 `useAdminForm` 即自动继承统一宽度。
- **验证**：`pnpm -F @vben/web-antd run typecheck` 通过；浏览器实测「新增门诊」「新增客户」弹窗宽度均为 640px，全部 label 宽度 130px 且起始位置一致，文本输入框 474px，下拉、数字、日期控件根元素与之等宽，无标签溢出、换行或压住输入框。

### 统一修复字数统计文本域只占半行（活动/公告/会员/积分商城，管理端）

- **原因**：与积分商城商品描述同源——Ant Textarea 开启 `showCount` 后包裹层为内联 `span` 且丢弃传入 `style`。活动简介/活动详情、公告内容、会员等级说明、会员权益说明等页面均受影响。
- **改动**：将修复从 `goods-modal.vue` 的局部样式上移为 `app.vue` 全局样式（`.ant-input-textarea-show-count { display:block; width:100% }`），删除商品弹窗内重复的 scoped 样式，一次覆盖所有带字数统计的文本域。
- **验证**：管理端类型检查通过；线上实测活动编辑弹窗「活动名称 / 活动简介 / 活动详情」均为 384px，计数 41/500、227/5000 正常显示。

### 管理端新增/编辑客户强制手机号必填（Base + 管理端）

- **改了什么**：
  1. 管理端「新增客户」「编辑客户资料」弹窗将手机号改为必填字段，增加大陆手机号格式校验，移除“留空也能建档”和“清空表示删除号码”的旧提示；提交时手机号不再传 `null` 或空串。
  2. 服务端 `createCustomer` 与 `updateProfile` 统一校验手机号非空且格式正确，编辑客户时始终重新加密写入手机号，禁止通过空串或省略字段清除号码。
  3. 继续沿用 `user.phone_hash` 全局唯一约束及写入前查重：同一手机号只能对应一条客户档案，因此「姓名 + 手机号」组合不会重复；重复时返回占用客户的友好提示。
- **原因**：客户手机号是医院建档身份识别、检索和后续微信认领档案的关键信息，新增和编辑均不应产生无手机号客户档案。
- **影响范围**：仅调整管理端客户新增/编辑表单及对应服务端校验，不修改数据库结构；同一姓名仍可使用不同手机号，同一手机号不可绑定不同姓名建档。
- **验证**：后端 `./gradlew :server:test` 通过；管理端 `pnpm -F @vben/web-antd run typecheck`、`oxlint` 通过。

### 清理包内垃圾文件与服务器孤儿图片（管理端 + 小程序）

- **改了什么**：删除小程序 `images/` 与管理端 `public/images/` 下的 `.DS_Store`；删除服务器 `uploads/` 中 4 个数据库未引用的旧图（2 个 70B png、2 个 3.9KB jpeg）；保留 `seed-mothers-day.jpg` 供 `demo-data.sql` 演示活动使用。
- **原因**：包内演示图迁移到服务器后，仅剩 tabBar 图标必须保留；`.DS_Store` 属于 macOS 垃圾文件会被打进小程序包，服务器无引用旧图占用空间且易误判。
- **验证**：数据库 7 个图片字段共 28 个引用文件全部存在、无缺失；孤儿图 URL 返回 404，在用图 200；管理端 dist 无 `.DS_Store`；小程序 1.0.4 上传成功（348,476 B）。

### 优化自动发券规则与新增客户弹窗标签布局（管理端）

- **改了什么**：为「新建/编辑自动发券规则」和「新增/编辑客户」弹窗单独配置 `labelWidth: 160` 与 `whitespace-nowrap`，弹窗宽度统一调整为 `640px`，确保「最低会员等级」「每人限领数量」「券有效期（天）」「首次就诊门店」等左侧标签保持单行展示，同时保证右侧输入控件有足够宽度。
- **原因**：Vben 表单默认标签宽度为 100px，上述中文标签叠加必填星号和帮助图标后会换行，造成表单行高不一致、视觉层级混乱。
- **影响范围**：仅调整两个管理端弹窗的表单标签与弹窗宽度，不涉及接口、校验规则或数据结构；管理端 `vue-tsc`、oxlint、ESLint、stylelint 检查通过。

### 修复积分商城「商品描述」输入框只占半行（管理端）

- **原因**：Ant Design Vue 的 Textarea 开启 `showCount` 时会把 textarea 包进内联 `span`，该包裹层不撑满父容器；且组件在 `showCount` 时主动丢弃传入的 `style`，导致直接加宽度无效，输入框只占半行、视觉上像被推到右侧。
- **改动**：`goods-modal.vue` 增加 scoped 样式，将 `.ant-input-textarea-show-count` 设为 `display:block; width:100%`，保留右下角「0/500」实时计数。
- **验证**：管理端类型检查通过；线上实测描述框与「商品名称」输入框均为 384px，计数正常显示。

### 通用自动发券触发器与生日券体系（Base + 管理端 + 小程序）

- **改了什么**：
  1. 自动发券规则新增 `triggerType`（业务事件/定时扫描）、`repeatType`（事件一次/每年/按业务周期）、提前天数、最低会员等级、未到店天数和发券后相对有效期；用户券新增 `issuePeriod`，按年份、会员等级或最近到店周期分别统计限领与幂等。
  2. 新增六类受控场景：新用户注册、会员等级升级、生日券、沉睡客户召回、被推荐人首消新人券、推荐人首消奖励券。业务入口统一调用 `CouponIssueRuleService.issue()`，触发类型必须与规则配置匹配。
  3. 新增每日定时任务：09:00 按出生日期和提前天数发放生日券；10:00 按客户最近到店时间发放沉睡召回券。两类任务逐用户独立事务，规则未配置、库存不足或已发放时只跳过，不影响其他用户。
  4. 用户表新增 `birth_date`，管理端客户建档/编辑和小程序「编辑资料」均可填写出生日期；注销账户、客户合并且数据导出同步覆盖出生日期。
  5. 管理端「发券规则」页面支持新场景、触发/重复方式、提前天数、最低会员等级、未到店天数配置；优惠券发放记录新增发放来源和发放周期。新增 `registration_coupon`、`birthday_coupon`、`member_upgrade_coupon`、`winback_coupon` 通知模板占位。
- **原因**：上一版只支持推荐关系触发的两种自动发券，生日券、注册券、升级券和召回券仍需要硬编码业务逻辑；同时限领按规则版本永久累计，无法表达每年生日券或每次到店周期召回券。
- **影响范围**：新增 `user.birth_date`、`coupon_issue_rule` 触发配置列、`user_coupon.issue_period`，均为加法式迁移；已有推荐规则默认按业务事件/事件一次运行。后端 `:server:test`、管理端 `vue-tsc`、小程序 `tsc --noEmit` 均通过。

### 优惠券发放记录展示客户姓名与手机号（Base + 管理端）

- **改了什么**：
  1. `GET /api/admin/coupons/records` 返回的 `UserCouponAdminDto` 新增 `userName`、`userPhone` 字段；`AdminCouponService.getUserCoupons` 按当页 `userId` 批量查询 `Users`（一次 `inList` 查询，避免 N+1），姓名取真实姓名、缺省回退昵称，手机号经 `PhoneCipherService.readPhone` 解密密文读取。
  2. 记录查询新增 `keyword` 参数：姓名/昵称模糊匹配、完整手机号走盲索引精确匹配、纯数字按用户ID精确匹配，受限账号仍限定在授权门店客户范围内；该匹配与姓名回退逻辑抽为 `ClinicScopeGuard.kt` 中的 `findUserIdsByKeyword`、`resolveUserName` 供积分与优惠券复用。
  3. 管理端「优惠券发放记录」将「用户ID」列替换为「客户姓名」「手机号」两列，姓名缺失时兜底显示「用户{id}」，手机号缺失显示「-」；筛选框由「用户ID」改为「客户」关键字（姓名/手机号/用户ID）。
- **原因**：原列表只展示数字用户ID、也只能按ID筛选，运营核对发券对象时无法直观确认是谁，需跳出页面到客户列表反查后再回来筛。
- **影响范围**：仅列表展示字段、一次批量用户查询与筛选条件，无表结构变更；新增字段均为可空，旧客户端不受影响；撤销、核销逻辑未变。后端 `:server:compileKotlin` 与管理端 `vue-tsc` 类型检查通过。

### 优惠券规则统一与发券快照体系（Base + 管理端 + 小程序接口）

- **改了什么**：
  1. 新增 `CouponRuleValidator`，预约、消费录入、后台扫码核销统一校验券归属、状态、有效期、券类型、使用门槛和适用科室；预约仅允许服务券，消费仅允许现金券，扫码支持现金券/服务券，不再允许各入口自行实现部分规则。
  2. 新增 `coupon_issue_rule` 表和管理端「优惠券管理 → 发券规则」页面，新人券、推荐奖励券按场景绑定模板 ID，可配置每次发放数量、每人限领、活动起止日期、启用状态和规则版本，不再按券名称硬编码查找模板。
  3. `coupon_template` 增加 `version`，`user_coupon` 增加券名称、类型、面额、门槛、适用科室、有效期、模板/规则版本、发券场景及 `issue_key` 快照；模板或规则后续修改只影响新券，历史券按发券时快照核销。`issue_key` 唯一索引保证新人券、推荐奖励券和推广领券的事件级幂等。
  4. 推荐首消奖励支持同时给被推荐人发新人券、给推荐人发推荐奖励券，并在消费结算结果和推荐人通知中展示；发券规则未配置、停用、活动期不匹配、达到限领或库存不足时仅记录日志，不阻断消费结算与积分/余额奖励。
  5. 后台扫码核销新增订单金额和关联预约上下文字段，现金券、有门槛券和限科室券按统一规则校验；新增 `SchemaMigration.migrateCouponRuleSnapshots()`，兼容历史券一次性回填快照。
- **原因**：原有规则分散在预约、消费、扫码三个入口，校验范围不一致，且新人券按名称硬编码，模板修改会追溯改变已发券的面额、门槛和有效期，存在跨渠道套用与财务审计风险。
- **影响范围**：新增 `coupon_issue_rule` 表和 `user_coupon` 快照列/唯一索引，均为加法式迁移；预约、消费、扫码统一规则，历史券按迁移时模板回填快照，后续规则修改不追溯。后端 `:server:test` 与管理端 `vue-tsc` 类型检查通过。

## 2026-12-14

### 包内演示图片迁移到服务器（Base + 管理端 + 小程序）

- **改了什么**：将 `clinic1-4`、`doctor1-8`、`banner-newcomer/ortho/recharge`、`avatar`、`mothers-day` 共 17 张图从小程序包与管理端 `public/images` 移出，改由后端 jar 内置（`resources/seed-images/`）在启动时释放为 `uploads/seed-*.jpg`；种子数据、`demo-data.sql`、小程序 `mockData`、邀请分享图统一改为 `/api/v1/files/seed-*.jpg`；`FileUploadService` 新增启动释放逻辑（已存在则跳过，不覆盖运营替换的文件）；小程序新增医生头像、默认头像、分享图的路径解析。
- **原因**：包内图运营无法替换，且小程序、管理端、数据库各存一份，改图容易不一致；统一收敛到服务器上传目录，后续换图无需发版。
- **影响范围**：小程序包 1.71MB → 339.6KB；线上 4 家门店、8 位医生、3 个活动、1 个用户头像已切换；无表结构变更；后端编译、管理端类型检查、小程序 `tsc --noEmit`、线上浏览器验证均通过。

### 清理已弃用商品旧图（Base + 管理端 + 小程序）

- **改了什么**：删除小程序包与管理端 `public/images/` 中已无线上引用的 `goods-electric.jpg`、`goods-toothbrush.jpg`；`DataSeedService` 种子默认封面不再为实物商品补旧图（`PointsGoodsSeed.coverImage` 允许为空），`demo-data.sql` 两个实物商品封面改为 `NULL`，小程序 `mockData.ts` 对应封面同步置空。
- **原因**：7 个商品封面已迁移到服务器 `/api/v1/files/`，旧包内商品图不再被任何线上数据引用，清理后避免误引用和冗余资源。
- **影响范围**：仅静态资源与种子/演示/mock 数据；门店、医生、活动、头像、tabBar 等仍在使用的包内图未动；无表结构变更。后端编译、管理端类型检查、小程序 `tsc --noEmit` 均通过。

### 积分商城封面补齐与后台预览修复（Base + 管理端 + 小程序）

- **改了什么**：
  1. 管理端 `public/images/` 同步小程序包内 19 张图片（门店、医生、轮播、商品、活动），修复数据库里 `/images/...` 封面在后台商品列表与编辑弹窗中裂图/空白的问题；列表缩略图与弹窗预览增加加载失败灰色占位。
  2. 启动播种为默认商品补封面（口腔检查 → `/images/clinic1.jpg`、电动牙刷 → `/images/goods-electric.jpg`），并为 `demo-data.sql` 导入的 5 个演示商品在封面为空时补默认图；已有非空封面一律不覆盖。
  3. `demo-data.sql` 三个服务类演示商品（洁牙券/检查套餐/涂氟券）补齐包内封面，不再显示占位图标。
  4. 小程序积分商城商品卡片 `<image>` 增加 `binderror`，封面加载失败时清空该商品封面并回落类型图标，避免卡片裂图。
- **原因**：种子与演示商品封面使用小程序包内路径 `/images/...`，但管理端站点没有这些图片，导致后台商品预览裂图或空白；小程序端在图片被删、域名未配置时也会出现整块裂图。
- **影响范围**：仅商品封面展示与种子数据补齐，无表结构变更；后端编译、管理端类型检查、小程序类型检查与本地浏览器页面验证均通过。小程序改动仅涉及代码，未上传微信后台。

### 新增部署记录文档与部署前检查脚本（Base）

- **改了什么**：
  1. 新增 [部署记录.md](file:///Users/wgp/Desktop/DentalClinic/doc/部署记录.md)：含「当前线上状态」对照表（jar/前端版本、服务单元、监听、回滚 jar、库与前端备份及核对命令）、倒序「记录索引」与每次部署详情（触发 ChangeLog 条目、变更范围、产物体积、备份与回滚点、执行步骤、验证结果）；回填 11-25 首上线至 12-14 共 6 条，`〔回溯〕` 标记按 jar 备份时间与 ChangeLog 反推的条目。
  2. 新增 `server/scripts/predeploy-check.sh`：一条命令输出记录基线（当前线上状态 + 最近 N 条记录），并 SSH 探测线上 jar/前端时间、`spring_DentalClinic` 状态、可回滚 jar 与库备份；`--no-remote` 只看本地，`DEPLOY_HOST` 可覆盖目标机。
  3. [部署说明.md](file:///Users/wgp/Desktop/DentalClinic/doc/部署说明.md) 新增「0. 部署前必读」，并在 6.1 更新流程首步接入该脚本、末尾补充「验证通过必须追加部署记录」。
- **原因**：此前部署无留痕，线上跑的是哪一版、能回滚到哪个 jar、上次遗留了什么，只能靠记忆与备份文件名反推；破坏性库迁移（如删列、删流水）一旦回滚失败，也缺少「代码可回退、数据只能还原 dump」的明确记录。
- **影响范围**：仅文档与本地运维脚本，无代码、接口与库变更；线上运行态未改动。

### 开发阶段彻底删除积分抵现金历史兼容与数据（Base + 管理端 + 小程序）

- **改了什么**：
  1. 从 `ConsumptionRecords` 实体和启动迁移中彻底删除 `points_used`、`points_deduct`；已有开发库启动时执行 `DROP COLUMN IF EXISTS`。
  2. 启动迁移清理 `points_record.source_type` 为 `points_deduct`、`points_revoke` 的历史流水，并根据剩余流水重算 `user_points_summary.total_balance`，避免流水与积分汇总不一致。
  3. 删除管理端、小程序和 API DTO 中所有 `pointsUsed`、`pointsDeduct`、`pointsReturned` 字段；消费结算、列表、详情、就诊费用明细不再返回或展示旧积分抵扣信息。
  4. 删除积分流水来源筛选项及文案映射中的“积分抵扣”“积分抵扣返还”；`AdminPointsService` 不再保留这两个来源分支。
  5. 消费撤销继续保留，但只回滚本金/赠送余额、消费积分、推荐奖励、优惠券、预约和累计消费，不再返还积分抵扣消耗值。
  6. 同步更新《支付抵扣流程与配置》《管理端-测试文档》和 mock 数据。
- **原因**：开发阶段确认不再需要积分抵现金历史字段、旧流水和撤销返还兼容逻辑；以完整、清晰的功能实现为主，避免无效字段和分支继续扩散。
- **影响范围**：积分抵现金从数据库、接口、管理端、小程序和撤销链路中完全下线。新增/已有开发库启动后会删除旧字段与旧积分抵现金流水。后端测试、管理端类型检查和小程序类型检查均已通过。

## 2026-12-13

### 积分抵现金流程下线，积分仅保留消费返积分与权益（Base + 管理端 + 小程序）

- **改了什么**：
  1. 消费录入不再接受 `usePoints`：移除 `ConsumptionDeductCalculator.calculatePointsDeduction`、`PointsDeductConfig` 及 `POST /api/admin/consumptions` 的积分数量校验；`ConsumptionSettlementDto` 移除 `pointsPerYuan` / `pointsMaxRatioPercent`，`pointsUsed` / `pointsDeduct` 降级为兼容历史记录的只读字段，新消费固定为 0。
  2. 启动播种 `seedPointsDeductConfigs` 改为 `seedConsumptionAndReferralConfigs`：自动清理 `points.deduct_enabled`、`points.deduct_points_per_yuan`、`points.deduct_max_ratio_percent` 三条废弃配置，只保留赠送余额抵扣比例与推荐活动参数。
  3. `consumption_record` 的 `points_used` / `points_deduct` 列保留，仅用于历史记录查询与撤销回滚，撤销逻辑仍按原值返还。
  4. 管理端：消费录入移除「积分抵扣」输入；列表移除积分抵扣列；详情/结算弹窗仅在历史记录有值时展示「历史积分抵扣」。
  5. 小程序：积分规则页移除积分抵扣说明，mock 流水删除抵扣记录，历史流水来源文案改为「历史积分抵扣」。
  6. 同步更新《支付抵扣流程与配置》《管理端-测试文档》中的抵扣链路、配置项与测试用例。
- **原因**：业务调整，积分不再抵扣现金，只用于消费返积分与积分权益。移除兑换汇率与单笔上限配置后，结算链路只保留会员折扣、优惠券、赠送余额与本金/微信支付，减少资损口径与对账复杂度。
- **影响范围**：新消费不再扣积分抵现；老客户历史消费记录仍可正常查看与撤销回滚。后端编译、管理端类型检查与线上部署验证均通过。

### 新增 lefthook 提交前检查（Base）

- **改了什么**：根目录 [lefthook.yml](file:///Users/wgp/Desktop/DentalClinic/lefthook.yml) 配置 pre-commit：Vue 单文件执行 oxfmt + oxlint + eslint + stylelint，JS/TS 执行 oxfmt + oxlint + eslint，样式执行 oxfmt + stylelint，Markdown 执行 oxfmt，均可 `stage_fixed` 自动修复并重新暂存；后端 Kotlin 编译耗时较长，不在提交阶段执行。
- **原因**：统一提交前格式化与静态检查口径，避免各端提交风格漂移；后端编译留给手动验证或 CI。
- **影响范围**：仅本地开发提交阶段；`LEFTHOOK=0` 或 `git commit --no-verify` 可临时跳过。本次 `goods-modal.vue` 已按 oxfmt 规则格式化。

## 2026-12-13

### 管理端新增积分商城商品配置与核销台（Base + 管理端）

- **改了什么**：
  1. 新增商品维护接口：`GET/POST /api/admin/points-mall/goods`、`PUT /api/admin/points-mall/goods/{id}`、`PUT /api/admin/points-mall/goods/{id}/status`（快捷上下架）、`DELETE /api/admin/points-mall/goods/{id}`。列表支持名称模糊搜索与状态筛选，返回库存总量、已兑换数、剩余库存、排序、状态与创建时间。
  2. 校验规则：名称非空且 ≤100 字、商品类型仅 `service`/`item`、积分价 >0、库存 ≥-1（-1 不限量）、限量库存不得低于已兑换数、排序 ≥0、封面与描述 ≤500 字。
  3. 删除策略：被兑换订单引用过的商品返回 409 并提示改为下架，避免历史订单失去商品溯源。
  4. 管理端「客户运营」新增「积分商城」菜单（`/customer-ops/points-mall` → `/points/mall/index`）：页内「商品配置 / 核销台」切换；商品配置含封面上传、类型/积分价/库存/排序/状态/描述表单、列表上下架与删除；核销台含核销码输入（支持扫码枪回车）与待核销订单分页列表，行内可「填入」核销码。
- **原因**：`points_goods` 表与 C 端兑换能力早已存在，但管理端只有核销接口，商品只能靠启动播种的两条默认数据，运营无法调价、改库存、上下架或上新，兑换活动无法自主运营；同时核销接口一直没有对应前端页面。
- **影响范围**：仅管理端积分商城接口与新增页面；商品维护复用 `points:view` / `points:manage` 权限（权限校验读的是登录时签发的 JWT 快照，新增权限码会让旧 token 全部 403），核销台沿用 `points_mall:redeem`。菜单与权限由启动播种幂等补齐并自动关联 super_admin。后端编译与管理端类型检查均通过。

## 2026-12-11

### 积分记录按客户归类并支持展开查看明细（Base + 管理端）

- **改了什么**：
  1. 新增 `GET /api/admin/points/users`：按 `user_id` 聚合积分流水，返回姓名、手机号、当前积分余额（`user_points_summary` 全量）、累计获得、累计消耗、流水条数、最近变动时间，按最近变动倒序分页（以客户为单位）。
  2. 汇总与明细共用 `buildRecordConditions`：关键字、来源、时间与门店权限条件同时作用于主表汇总和展开明细，保证「汇总条数」与「明细条数」一致；当前余额不受筛选影响。
  3. `GET /api/admin/points/records` 恢复 `userId` 精确查询（含 `requireUserInScope` 越权校验），供展开明细使用。
  4. 管理端积分记录页改为主表一行一个客户，行首展开箭头懒加载该客户最近 50 条流水（来源中文、变动积分、变动后余额、描述、时间），超出提示总数；筛选变化后明细按新条件重新加载。
- **原因**：原先按流水平铺展示，同一客户的多条记录散落在不同页码，运营无法直接看出某个客户的积分来龙去脉；按客户归类后可直接对账「余额 / 累计获得 / 累计消耗 / 条数」。
- **影响范围**：仅管理端积分记录接口与页面，新增接口不改变原流水接口行为；受限门店账号仍只看到授权门店客户。本地接口联调与浏览器展开验证均通过，后端编译与管理端类型检查无错误。

### 积分记录展示用户姓名/手机号与中文来源（Base + 管理端）

- **改了什么**：
  1. `AdminPointsService.getPointsRecords` 按当页流水的 `user_id` 批量关联 `user` 表，`PointsRecordAdminDto` 新增 `userName`（真实姓名优先，回退昵称）、`userPhone`（`PhoneCipherService.readPhone` 解密完整号码）、`sourceLabel`（来源中文文案）。
  2. 新增 `pointsSourceLabel` 统一中文化来源，覆盖消费/充值/签到/完善资料/评价/推荐/兑换/抵扣/返还/撤销/过期/管理员调整/档案合并，并兼容历史数据的 `signup`、`referral` 别名；未知来源兜底「积分变动」。
  3. 记录列表筛选由 `userId` 改为 `keyword`：姓名/昵称模糊匹配、完整手机号走 HMAC 盲索引精确匹配、纯数字兼容按用户 ID 查；受限门店账号的用户可见范围仍先收敛再与关键字取交集。
  4. 管理端 `records.vue`：`用户ID` 列替换为「用户姓名」「手机号」两列（姓名为空回退「用户{ID}」，手机号为空显示 `-`），「来源」列改展示 `sourceLabel`；筛选项改为「姓名/手机号/用户ID」输入框与中文来源下拉。
- **原因**：积分记录只显示内部 `user_id` 和英文 `sourceType`，运营无法直接识别客户，也难以判断流水来自哪类业务，查账时必须再拿 ID 去客户页反查。
- **影响范围**：仅管理端积分记录查询接口与页面；返回新增字段、`userId` 参数被 `keyword` 取代（管理端为唯一调用方），管理端类型检查与后端编译均通过。

## 2026-12-10

### 修复线上「新增客户」提交报权限错误（Base）

- **改了什么**：`POST /api/admin/customers` 的权限校验由 `customer:create` 改为复用 `customer:update`，并从 `DataSeedService` 的权限种子里移除 `customer:create`；接口注释与种子注释补充说明原因。
- **原因**：管理端 RBAC 校验的权限列表固化在登录时签发的 JWT 里（`RbacPlugin` 只读 `principal.permissions`）。新增功能引入全新权限码后，所有账号手里的旧 token 都不包含它，提交必然 403；非超级管理员的自定义角色即使重新登录，也必须先在角色管理里手动勾选才能用。建档与调整余额/等级/备注同属「维护客户档案」，复用已有权限码可让升级后立即生效、无需改动任何角色配置。
- **影响范围**：仅「新增客户」接口的权限判定；拥有「更新客户信息」权限的角色（含超级管理员、门店店长）升级后可直接建档。`customer:create` 若已在库中存在则保留为历史数据，不再被任何接口引用。

### 修复客户档案合并报「服务器内部错误」（Base）

- **改了什么**：重写 `CustomerIdentityService.mergeReferrals`，不再按条件批量 UPDATE 推荐关系，改为逐条判定——来源作为推荐人的关系逐条改指向保留档案，被推荐人已由保留档案推荐过、或合并后变成自荐的作废并连带删除其推荐奖励；来源作为被推荐人的关系在保留档案已有推荐人时作废，否则改挂到保留档案；最后清理指向已删关系的孤儿奖励以及合并后变成自荐的关系与奖励。`user.referred_by` 的同步口径不变。
- **原因**：`referral_relation` 上有部分唯一索引 `ref_rel_uk_referee_real`（`referee_id` 唯一，排除自荐行）。来源档案存在多条自荐关系（实测 #87 有两条 `(87,87)`）时，一次性把 `referrer_id` 改成保留档案，会让同一个 `referee_id` 瞬间出现多条真实关系，直接触发 `duplicate key value violates unique constraint "ref_rel_uk_referee_real"`；该原始约束异常不属于 `ConflictException`，落到 StatusPages 兜底分支返回 500，前端只显示「服务器内部错误」。
- **影响范围**：仅管理端 `POST /api/admin/customers/{id}/merge` 的推荐关系合并逻辑，其余业务数据（预约、消费、充值、钱包、积分、券、标签、门店关系）的合并口径不变。合并后仍保证「同一被推荐人至多只有一个真实推荐人」。

## 2026-12-09

### 修复优惠券模板页工具栏按钮紧贴（管理端）

- **改了什么**：`coupon/index.vue` 的 `#toolbar-tools` 内四个按钮（新建优惠券/定向发券/扫码核销/统计）用 `div.flex.items-center.gap-2` 包裹，统一 8px 间距。
- **原因**：ant-design-vue 的 reset 样式会给 Button 根节点注入 `margin: 0`，直接写在按钮上的 `mr-*` 会被覆盖；而 `#toolbar-tools` 容器本身没有 gap，多个按钮就贴在一起。
- **影响范围**：仅该页按钮排布，无接口与数据变更。

### 管理端补齐消费/发券/推荐/积分规则的删除与撤销能力（Base + 管理端）

- **改了什么**：
  1. 新增 `POST /api/admin/consumptions/{id}/revoke`：单事务反向回滚整笔消费——退还本金与赠送余额（写 `consume_revoke` 资金流水）、返还积分抵扣消耗的积分、扣回本单发放的消费积分、按流水回退推荐奖励（积分/赠送余额，写 `referral_revoke`）、优惠券恢复未使用并回退模板 `used_quantity`、预约从 `completed` 退回 `confirmed`、递减 `user_member_level.accumulated_consumption`、消费记录置为 `revoked`，并给客户发送站内信。仅允许 `payment_status=success` 且未撤销的消费；积分或赠送余额不足以扣回时整单拒绝并给中文提示。权限码 `consumption:revoke`（种子目录新增，super_admin 启动时自动授予）。
  2. 新增 `POST /api/admin/coupons/user-coupons/{id}/revoke`：仅未使用的券可撤销，删除用户券并回退模板 `issued_quantity`；已核销返回 400 并提示走消费撤销。
  3. 新增 `DELETE /api/admin/referrals/rewards/{id}`：仅 `pending` 奖励可删除，已发放返回 400 并提示通过消费撤销或积分/余额调整回收。
  4. 新增 `DELETE /api/admin/points/rules/{id}`：已被积分流水（`source_type=action_type`）引用时返回 409，提示改为停用；未被引用才物理删除。
  5. `referral_reward` 新增 `consumption_record_id` 列（启动迁移 `ADD COLUMN IF NOT EXISTS`），推荐奖励落库时记录触发它的消费单；撤销消费时据此找出本单奖励并标记为 `revoked`，同时把首消关系恢复为未首消。
  6. 管理端四个列表页补操作入口：消费流水「撤销」、券发放记录「撤销」、推荐奖励「删除」、积分规则「删除」，均带二次确认；消费撤销成功后提示退还/扣回金额与积分。
- **原因**：此前管理端只能新增不能回退，录错一笔消费或发错一张券后无法纠正；积分规则、推荐奖励也只有增改没有删除，线上数据只能靠人工改库。
- **影响范围**：仅新增接口与页面按钮；消费撤销按资金流水与积分流水的 `user_id` 判定受益人（被推荐人也有注册奖励，不能按奖励记录上的 `referrer_id` 扣），历史消费若在本次升级前结算则没有 `consumption_record_id`，撤销时不回退推荐奖励。撤销为不可恢复操作，务必先核对流水。

### 修复业务表主键与 id 序列错乱、积分商城 401 等接口问题（Base）

- **改了什么**：
  1. `SchemaMigration` 新增两步启动迁移：① 全库 43 张业务表补主键，重复 id 保留首行、其余行 id 顺延到 max(id) 之后，并把自增序列推到不低于 max(id)（只向上对齐）；② 补齐实体声明但历史建表漏建的唯一索引（有重复值时告警跳过）。
  2. `points_mall` 路由包上 `authenticated{}`，并在权限目录新增 `points_mall:redeem`（积分商城核销），修复待核销列表与核销接口恒返回 401「未认证」。
  3. 扫码核销成功回执改用具名 DTO `ScanRedeemResponse(couponName, faceValue)`，替代 `mapOf` 混类型写法。
  4. `POST /api/admin/config/notifications` 返回新建 id（原先 `data=null`，前端无法删除刚建的规则）。
  5. 轮播图 `activityId` 保持可空并在服务层给出「请选择轮播图对应的活动」中文提示，不再让前端收到 kotlinx 反序列化英文异常。
- **原因**：建表脚本只给 `admin_user` 建了主键；历史数据多为显式 id 导入，序列 `last_value` 远落后于 `max(id)`（如 clinic 序列=1 而 max=12），新增记录会复用已有 id，导致列表出现两条同 id、按返回 id 编辑/删除命中别人记录；`admin_permission`、`admin_system_config` 等表还因种子脚本重复插入出现同 id 不同内容的行。
- **影响范围**：仅服务端启动期 schema 迁移与上述接口；迁移幂等，重复启动无副作用。核销与发券返回字段不变。

### 修复门店签到码接口序列化报错（Base）

- **改了什么**：
  1. 新增 `ClinicCheckinCodeResponse(clinicId, name, code)`；`GET /api/admin/clinics/{id}/checkin-code` 由 `call.ok(mapOf(...))` 改为返回该 DTO。
  2. 核对其余 15 处 `ok(mapOf(...))` 均为单一值类型（如 `"id" to id`），无需调整。
- **原因**：`mapOf` 里混存 `Long` 与 `String` 时 Kotlin 把泛型推断成交叉类型 `Map<String, Comparable<*> & Serializable>`，kotlinx.serialization 无对应序列化器；序列化器按 `ApiResponse<T>` 整体解析，导致错误信息误报为「Serializer for class 'ApiResponse' is not found」，签到码弹窗直接 400。
- **影响范围**：仅该接口的响应类型；返回字段不变，管理端签到码弹窗无需改动。

### 管理端卡片间距修复（管理端）

- **改了什么**：
  1. 优惠券统计页：5 张指标卡由 `Row/Col`（4 列 + 1 张孤卡换行）改为 `grid lg:grid-cols-5` 等宽一行，卡片用配置数组 `v-for` 渲染；「各模板使用情况」卡片外包 `div.mt-6`，与指标卡间距 16px → 24px。
  2. 看板页：「经营趋势」「推荐人 TOP10」两张 Card 的 `mt-4`/`mb-4` 移到外层 `div`。
  3. 客户合并、优惠券核销、优惠券发放三个弹窗的 Alert 提示，`mb-3`/`mb-4` 移到外层 `div`。
- **原因**：`ant-design-vue` 的 `resetComponent` 会给 Card/Alert/Tag/Table 根节点注入 `margin: 0`，该样式由 CSS-in-JS 以「未分层」方式插入，按层叠规则优先于 Tailwind v4 位于 `@layer utilities` 的工具类，导致写在 ant 组件上的 `mt-*`/`mb-*` 全部失效（实测 computed `marginTop` 为 0，统计页因此出现指标卡与表格卡片紧贴）。`Row` 的 grid 样式不含 margin 重置，故 `Row class="mt-4"` 正常。
- **影响范围**：仅管理端三处页面/弹窗的间距与指标卡排布，无接口与数据变更；后续新增页面应避免把间距类直接写在 ant 组件上。

### 消费积分与推荐奖励改按真实支付计算（Base + 小程序）

- **改了什么**：
  1. `ConsumptionDeductCalculator.calculateConsumptionPointsBase`：消费积分基数 = 充值本金 + 微信支付，赠送余额 `bonusUsed` 与积分抵扣不计入。
  2. 消费结算发积分、推荐「持续奖励」基数、奖励通知文案同步改用真实支付金额（`ReferralRewardService.settleConsumptionReward` 参数由 `payAmount` 改为 `realPayAmount`）；`AdminTables` 注释同步修正。
  3. 小程序积分规则、推荐规则文案改为「每真实支付 1 元积 1 分，赠送余额消费不计积分」。
  4. 新增单测覆盖基数计算。
- **原因**：赠送余额属营销让利，按其实付金额发积分等于二次让利，推荐持续奖励也会被虚拟支付抬高。
- **影响范围**：积分与推荐奖励的发放口径（历史已发积分不追溯）；`consumption_record` 表结构与拆分逻辑不变。

### 小程序充值页交互优化（小程序）

- **改了什么**：套餐选中态由对象引用比较改为按索引 `selectedIndex` 判定，避免 `setData` 重建对象后选中态失效；补充点击反馈（`hover-class`）与选中态渐变、阴影、微位移、赠送金额高亮；`project.config.json` 的 appid 切换为 `wxad40e218d63528ed`。
- **原因**：原选中判断依赖对象引用，交互反馈弱，选中的套餐不总是可见。
- **影响范围**：仅小程序充值页样式与选中逻辑、开发者工具项目配置。

### 管理端时间显示统一格式化（管理端）

- **改了什么**：
  1. 列表列统一用 `@vben/utils` 的 `formatDateTime` 输出 `YYYY-MM-DD HH:mm:ss`：消费时间、券使用/发放时间、管理员最后登录/创建时间、角色创建时间、审计时间、推荐发放/创建时间、推荐注册/首消时间、充值支付/创建时间、积分过期/创建时间、通知触发时间。
  2. 详情/结果弹窗同步：消费详情与结算结果、审计详情、预约详情（到店/完成/申请/审核时间）、客户详情（注册/最近到店/最近消费/预约与消费记录/积分有效期）。
  3. 客户详情里原先自写的 `formatTime` 改为复用 `formatDateTime`（空值仍显示 `-`），避免两套格式化逻辑。
  4. 纯日期语义字段（预约日期、生日、券有效期、活动/公告/轮播生效失效日期、排班与营业时段）保持 `YYYY-MM-DD` 或 `HH:mm`，不补 `00:00:00`。
- **原因**：各页面此前混用后端 ISO 串（`2026-12-08T20:31:44.123`）、裸字符串与自行截断，同一时间在不同页面显示不一致。
- **影响范围**：仅管理端展示层，接口与存储格式不变。

### 客户删除 + 详情时间格式（管理端）

- **改了什么**：
  1. 新增 `DELETE /api/admin/customers/{id}`（权限 `customer:delete`）：没有任何业务痕迹的空档案物理删除（钱包/积分汇总/站内消息/上传文件一并清理），有业务数据的转为逻辑删除 `status=0`，预约、消费、资金流水全部保留。
  2. 删除前统一校验：钱包本金/赠送余额不为 0、积分不为 0、存在未完成预约（pending/confirmed/arrived）、存在未使用优惠券时直接拒绝并提示先清算，避免删除后无法对账。
  3. 客户列表新增「状态」筛选（默认只看正常客户，可切到「已删除」），列表行与详情弹窗对已删除客户显示红色「已删除」标签，编辑/调整/合并/删除按钮对已删除客户隐藏。
  4. 客户详情弹窗的注册时间、最近到店、最近消费、预约/消费记录时间统一由 ISO 串改为 `YYYY-MM-DD HH:mm:ss`。
  5. 权限目录补 `customer:delete`，super_admin 启动时自动补授；自定义角色需在角色页手动勾选。
- **原因**：前台误建的重复档案无法清理（占着手机号），历史客户又需要可追溯地「删除」；详情页直接展示 `2026-12-08T20:31:44.123` 对店员不可读。
- **影响范围**：`CustomerService.listCustomers/getCustomerDetail/deleteCustomer`、`CustomerIdentityService.deleteBlankAccount`（改为可复用）、客户列表与详情组件；接口新增查询参数 `status`，旧调用不传时默认只返回正常客户。

## 2026-12-08

### 部署文档补齐面板托管形态（文档）

- **改了什么**：
  1. 3.5 由「手工 `java -jar … > logs/server.log &`」改为「面板点启动」流程，并强调两个启动要素分别落在启动参数与环境变量里，禁止手工起进程抢 8090。
  2. 3.6 标题调整为「面板项目配置」，并在末尾补日志双落点说明：`/www/wwwlogs/java/springboot/DentalClinic.log`（面板 stdout/stderr）与 `/www/jar/logs/server.log`、`error.log`（logback 应用日志，按天+50MB 滚动）。
  3. 3.4 增加醒目提示：`/www/jar/server.env` 只作留档，实际生效的是面板表单重生成的 `/var/tmp/springboot/vhost/env/DentalClinic.env`，改完必须同步面板。
  4. 第 6 节拆成「6.1 更新（SSH）」与「6.2 回滚」，回滚补全 jar/env/前端/数据库四步命令。
- **原因**：文档 3.5 仍保留自建单元时代的手工启动方式，与面板托管现状冲突，容易误起第二个 java 进程或改错环境变量位置。
- **影响范围**：仅文档，无代码与线上变更。

### 修复管理端登录后提示「服务器内部错误」（admin_user 重复 id）（修复）

- **改了什么**：
  1. 数据修复（已在生产执行，备份 `db_before_adminfix_20261208_2239.sql`）：`zhao` 由 `id=1` 改为 `id=3`，20:43 之后新增的角色/门店映射同步迁到 `id=3`，清理重复的 `(user_id, role_id)` 行，`admin_user_id_seq` 对齐到 `max(id)=3`，并给 `admin_user` 补上主键。
  2. `SchemaMigration` 新增 `migrateAdminUserPrimaryKey`：启动时幂等检查，缺主键则补、序列只向上对齐 `max(id)`；若已存在重复 id 只打 ERROR 提示人工合并，不自动删账号。
  3. `VbenRoutes` 的 `GET /user/info` 把 `.single()` 改为按 `createdAt` 取最新一条、查不到抛 `ForbiddenException`，避免同类脏数据直接把接口打成 500。
- **原因**：早期建表漏了 `admin_user` 主键，且 `admin_user_id_seq.last_value=1` 落后于 `max(id)=2`，新建账号 `zhao` 复用了 `id=1` 与 `admin` 撞号；`admin` 登录后按 id 查出两行，`.single()` 抛 `IllegalArgumentException: Flow has more than one element`，前端显示「服务器内部错误」。
- **影响范围**：仅管理端登录链路与启动迁移，业务代码逻辑未变。已验证：`/api/admin/user/info`、`/auth/codes`、`/menu/all` 均 200，公网首页 200，重启后日志无 ERROR；`admin/wgp/zhao` 分别为 id 1/2/3。

### 后端改由宝塔 Java 项目托管，start.sh 改为委托 systemd（运维变更）

- **改了什么**：
  1. 服务器上 `dentalclinic.service` 已 `disable` 并停止（unit 文件保留作回滚）；`spring_DentalClinic`（宝塔 Java 项目 `DentalClinic` 生成）解除 `mask` 并接管 8090，面板可正常显示/启停。
  2. `/www/jar/start.sh` 内容由「直接 `exec java -jar … >> logs/server.log`」改为「`exec systemctl start spring_DentalClinic`」，避免手工执行时起第二个 java 进程抢 8090、日志分叉两个文件。
  3. `doc/部署说明.md` 3.6 重写为面板托管配置表（项目目录 `/www/jar`、jar `server-all.jar`、参数 `-config=application-local.yaml -port=8090`、JVM `-Xms256M -Xmx768M`、端口 8090、环境变量逐项来自 `server.env`、开启自启）；第 6 节更新命令、常见问题与「当前部署清单」同步改为 `spring_DentalClinic` 与 `/www/wwwlogs/java/springboot/DentalClinic.log`。
- **原因**：面板里 Java 项目长期显示「未启动」，无法从面板启停与看日志；实际运行入口是自建 systemd 单元，两套入口并存容易误点出双实例。
- **影响范围**：仅启动方式与运维路径，业务代码与 jar 行为不变。已验证：`spring_DentalClinic` 为 `active/enabled`，8090 单实例监听，公网首页与 `/api/v1/clinics` 均 200，面板日志文件有输出，`/www/jar/start.sh` 自测 `exit=0`。注意：`/var/tmp/springboot/vhost/env/DentalClinic.env` 与启动脚本每次启动按面板配置重生成，环境变量只能在面板表单里改。

### 修复未启用微信支付时的商户私钥读取报错（修复）

- **改了什么**：
  1. `common/wx/WechatConfig.kt` 抽出 `loadPrivateKeyPem`：只有 `WECHAT_MCH_ID` / `WECHAT_API_V3_KEY`（32 位）/ `WECHAT_MERCHANT_SERIAL` / `WECHAT_PAY_NOTIFY_URL` 全部配齐时才去读 `WECHAT_PRIVATE_KEY_PATH`；未配齐时直接跳过并记一条 INFO，读文件失败也只在「支付确已启用」的前提下按 ERROR 记录。
  2. `server/.env.prod.example` 的 `WECHAT_PRIVATE_KEY_PATH` 与 `WECHAT_PAY_NOTIFY_URL` 默认改为空值，并注明未启用支付时必须留空。
  3. `doc/部署说明.md` 3.4 增补该项要点，常见问题表新增「启动日志报读取商户私钥文件失败」一行。
  4. 服务器 `/www/jar/server.env` 注释掉遗留的私钥路径（备份为 `server.env.bak_20261208_2215`）后重启服务。
- **原因**：`server.env` 由 `.env.prod.example` 复制，示例里默认写着 `/opt/dentalclinic/apiclient_key.pem`，而该文件并未挂载；`APP_ENV=local` 下支付本来就降级为 mock，不需要私钥，旧逻辑却无条件读文件，导致每次启动都出现一条 ERROR 与完整堆栈，掩盖真正的启动故障。
- **影响范围**：仅日志级别与配置示例，支付启用后的行为不变（参数齐全仍会读私钥，失败仍按 ERROR 处理）。已在服务器验证：重启后启动日志只剩「支付配置不完整」的 WARN 与「启动预检通过」，无 ERROR。

### 小程序登录/补绑手机号自动接管门店档案（修复）

- **改了什么**：
  1. `utils/api.ts` 的 `bindPhone` 返回类型扩展为 `{ phone, userId?, accessToken?, refreshToken? }`，与后端 `bind-phone` 新响应对齐。
  2. `pages/profile-edit/profile-edit.ts` 的 `onReauthorizePhone`：收到新 token 时先写入 `token`（`app.setToken`）与 `refreshToken`（本地存储），再重新拉取资料；避免旧账号已被服务端删除后继续带旧凭证请求。
  3. `pages/index/index.ts` 登录成功后，若回带的 `userId` 与本地缓存的用户 ID 不一致（登录时发生了档案身份转移），强制重新拉取用户资料，不再直接使用旧缓存。
- **原因**：门店先给患者建档（占位 openid），患者再用同一手机号授权时会撞手机号唯一索引而报 409；后端改为「空号身份转移」后档案 ID 会变化，token 里的 subject 随之失效，小程序必须替换登录态，否则后续接口全部打到已删除的账号上。
- **影响范围**：仅手机号授权与登录后的资料刷新逻辑；`phone` 字段仍照旧回填，未发生身份转移时行为不变。

### 小程序消费明细展示支付拆分与积分抵扣（修改）

- **改了什么**：
  1. `types/index.ts` 与 `utils/api.ts` 的消费记录/消费详情类型补充 `principalUsed`、`bonusUsed`（就诊详情另加 `pointsUsed`、`pointsDeduct`）。
  2. `pages/medical-record-detail/medical-record-detail.wxml` 的费用明细由「余额抵扣 / 微信支付」改为「本金 / 赠送 / 微信」，并在发生积分抵扣时展示抵扣金额与消耗积分。
  3. `pages/points/points.wxml` 的积分规则文案由「最高抵扣 20%」改为「最高抵扣 10%（以系统当前规则为准）」。
- **原因**：后端已把钱包支付拆成本金与赠送两笔并引入赠送余额抵扣上限，小程序继续显示「余额抵扣」合计会让患者对不上账；积分抵扣比例已由 20% 调整为 10%，且该比例可在管理端热改，文案不应写死旧值。
- **影响范围**：纯展示层改动，未改变结算与积分计算逻辑；旧数据缺少新字段时按 0 展示。

### 赠送余额抵扣上限与消费支付拆分（新增）

- **改了什么**：
  1. 新增 `common/config/GiftDeductConfig.kt`：赠送余额单笔最高抵扣比例（配置键 `wallet.gift_deduct_max_ratio_percent`，默认 10%，限定 0..100，读取失败回落默认值）。
  2. 新增 `admin/service/ConsumptionDeductCalculator.kt`（纯计算对象，含 `calculatePointsDeduction` / `calculateGiftDeductCap` / `splitWalletPayment`）与单元测试 `server/src/test/kotlin/ConsumptionDeductCalculatorTest.kt`，把原先散在 `ConsumptionAdminService` 里的积分与余额拆分算法抽出来。
  3. `ConsumptionAdminService`：扣款顺序由「先本金后赠送」改为「赠送余额优先且不超过上限，剩余由本金补足，仍不足记为微信支付」，并分别落库本金/赠送金额；结算 DTO 增加 `principalUsed`、`bonusUsed`、`giftDeductCap`、`giftMaxRatioPercent`、`pointsPerYuan`、`pointsMaxRatioPercent` 快照，消费说明文案同步拆分本金与赠送余额。
  4. `admin/entity/AdminTables.kt` 的 `ConsumptionRecords` 新增 `principal_used`、`bonus_used` 两列；`common/config/SchemaMigration.kt` 加列并用 `wallet_transaction`（change_type=consume）回填历史拆分，无流水的旧单兜底按 `principal_used = balance_used`。
  5. 积分抵扣默认上限由 20% 调整为 10%：`PointsDeductConfig` 默认值、`DataSeedService` 播种值同步；播种改为「已存在则只补描述与 min/max 元数据，仅当旧值仍为 20 且 `updated_by` 为空时升级默认值」，不覆盖管理端主动改过的比例。
  6. `MembershipAdminService` 把标签覆盖写入抽成文件级 `replaceUserTags`，供客户标签设置与建档/资料编辑共用同一套校验。
  7. 用户端 `ConsumptionRecordService`、`MedicalRecordService` 的消费 DTO 增加 `principalUsed`、`bonusUsed`（就诊详情另加 `pointsUsed`、`pointsDeduct`）。
  8. 管理端消费模块列表新增「赠送余额支付」列，详情弹窗与结算结果弹窗拆分展示本金/赠送/微信支付、积分抵扣与本单抵扣上限。
  9. 文档：新增 `doc/支付抵扣流程与配置.md`，更新 `doc/API-消费记录模块.md` 字段说明与 `doc/管理端-测试文档.md`（CONS-05 改 10%，新增 CONS-09 赠送余额上限、CONS-10 规则热更新）。
- **原因**：赠送余额此前与本金余额混在一起无上限抵扣，充值送的金额可以在单笔消费里一次用光，与「赠送余额是营销让利、需控制单笔消耗」的口径不符；积分抵扣上限也已由业务确认为 10%。口径改到系统配置后，比例、汇率可由管理端热改，避免每次调整都改代码。
- **影响范围**：消费结算的支付拆分与落库字段变化，`Http 结算` 响应新增字段属增量、老前端不受影响；历史消费记录在服务启动时由 `SchemaMigration` 回填一次（幂等）；`ConsumptionDeductCalculatorTest` 覆盖金额边界并通过。管理端需重发产物、后端重启后生效。

### 门店为到店客户建档与客户资料编辑（新增）

- **改了什么**：
  1. `admin/entity/AdminTables.kt` 新增常量 `MANUAL_CUSTOMER_OPENID_PREFIX = "manual_"`：到店客户可能没有微信身份，建档时用 `manual_<uuid>` 占位 openid。
  2. `BusinessServices.kt` 的 `CustomerService` 新增 `createCustomer`（校验姓名/门店范围/手机号，写入占位 openid、`source_type=store_entry`，同时初始化钱包、普通会员等级、标签与首次就诊门店关系）与 `updateProfile`（`phone` 为 null 不改、空串清除、其余重新加密并做唯一性预检，重复时回可读的 409 指向已有客户）。
  3. `BusinessResponse.kt` 新增 `CreateCustomerRequest`、`UpdateCustomerRequest`；`BusinessRoutes.kt` 新增 `POST /customers`（权限 `customer:create`）与 `PUT /customers/{id}/profile`（权限 `customer:update`）。
  4. `DataSeedService` 权限种子新增 `customer:create`（到店客户建档）。
  5. 管理端 `api/customer.ts` 增加 `createCustomer`、`updateCustomerProfile`；新增 `views/customer/profile-modal.vue` 新增/编辑共用弹窗；`views/customer/index.vue` 增加「新增客户」按钮、行内「编辑」入口与操作列宽度。
- **原因**：用户可能直接到店消费，此前只能等患者自己用小程序注册，门店无法先建档，导致到店客户无法录入消费、也无法后续认领。
- **影响范围**：`super_admin` 启动时按 `permission_code` 判重并自动补授 `customer:create`，自定义角色需在角色管理里手动勾选；建档客户的手机号同样写入密文与盲索引，与该号码的微信登录自动认领配套生效。

### 修复手机号重复导致的 409 并支持档案合并（修复）

- **改了什么**：
  1. 新增 `common/CustomerIdentityService.kt`：`findByPhone`（盲索引精确查档案）、`isBlankAccount`（无预约/消费/充值/流水/积分/兑换/券/标签/会员等级/门店关系/推荐，且钱包与积分为 0）、`takeOverStoreProfile`（门店占位档案接管当前微信 openid/unionid、补空缺昵称头像性别、删除空号）、`mergeInto`（迁移业务数据后删除来源档案）。
  2. `UserAuthService`：登录的「静默登录后再授权手机号」分支新增 `takeOverIfBlank`，与 `bindPhone` 共用同一套规则——号码属于真实微信账号或当前账号已有业务数据时回 409（提示联系门店核实/合并），号码属于门店占位档案且当前是空号时身份转移并按新档案 ID 重新签发 token；`bindPhone` 返回值由手机号改为 `BindPhoneResult`。
  3. `UserAuthRoutes`：`bind-phone` 响应扩展 `BindPhoneResponseDto`（`userId`/`accessToken`/`refreshToken` 可空），并新增 `PhoneAlreadyBoundException`、`ConflictException` → 409 的显式映射（此前落入 500）。
  4. 管理端新增档案合并兜底：`POST /customers/{id}/merge`（`{id}` 为保留档案，body `sourceId` + `reason`），迁移预约/消费/充值/钱包/积分/会员等级/优惠券/标签/门店关系/推荐关系后删除来源档案；资金与积分流水整体改挂并补一条 0 金额说明流水，保证「流水累加 = 余额」对账等式成立，会员等级取高，推荐关系按 `ref_rel_uk_referee_real` 部分唯一索引处理自荐与冲突。
  5. 管理端 `api/customer.ts` 增加 `mergeCustomers`，新增 `views/customer/merge-modal.vue`（选被合并客户 + 填原因 + 不可撤销提示），客户列表操作列增加「合并」。
- **原因**：门店先建档（占位 openid）后患者再用同一手机号授权登录/补绑时，`cuser_uk_phone_hash` 唯一索引必然冲突，原代码只有登录认领一条路，`bind-phone` 只做 UPDATE，补绑必定 409；两边都有数据时也只能返回 409 而没有处理手段。
- **影响范围**：身份转移会删除当前空号并更换登录档案 ID，客户端必须用回带的 token 替换本地登录态（老客户端只读 `phone` 仍兼容，但会继续持旧 token）；合并接口不可撤销，需 `customer:update` 权限，操作由审计拦截器记录。后端需重启、管理端需重发产物后生效。

### 清除注释中残留的 game 字样（修改）

- **改了什么**：`admin/service/DataSeedService.kt` 菜单播种注释「刻意排除 game/queue/task 等无后端路由的模板遗留页」删去 game；`client/e2e/ui-state/ui-state.spec.ts` 顶部覆盖说明中「dropped together with the game module」改为「the legacy template module」，并去掉分句里的 game 前缀。
- **原因**：game 模块的权限数据、菜单与测试示例已全部清理，注释里继续点名 game 属于过期说明，容易误导后续维护者去找不存在的模块。
- **影响范围**：纯注释改动，无编译产物与运行时行为变化。

### 小程序移除 isGameTourist 冗余字段（修改）

- **改了什么**：`app/XianTong/project.config.json` 删除 `"isGameTourist": false`，`appid` 仍为 `wxfeb7fa172e91e2e5`。
- **原因**：该字段是微信开发者工具为小游戏项目自动写入的开关，本项目为普通小程序，属于工具生成的冗余配置；上一轮把它随 `minified` 一并提交了，本次清理掉。
- **影响范围**：仅开发者工具项目配置；若后续用工具打开项目，工具可能再次写回该字段，属于正常现象。

### 清理 game 模板遗留数据（修改）

- **改了什么**：
  1. 生产库 `dental_clinic`：删除 `admin_permission` 中 `id=44 / game:list / 查看游戏活动 / module=game` 一行，以及引用它的 1 条 `admin_role_permission`（super_admin）。删除前用 `pg_dump -t admin_permission -t admin_role_permission` 备份到 `/www/backup/game_cleanup_20261208_2048.sql`。全库 45 张表按文本列扫描无其他 game 命中，`admin_menu` 无 game 菜单，`game*` 表/列均不存在。
  2. `client/e2e/system/audit-log.spec.ts`：示例数据 `targetResource: 'game'` → `'coupons'`、筛选值 `game` → `coupons`、`TEST_GAME/Test Game` → `TEST_COUPON/Test Coupon`，与后端 `AuditInterceptor` 取 `/api/admin/coupons` 首段的真实口径一致。
- **原因**：`game:list` 是 vben 模板遗留权限项，后端无任何 game 路由，菜单种子也已刻意排除 game 页；残留权限会让角色管理里出现无对应页面的「查看游戏活动」勾选项。
- **影响范围**：生产库权限项由 67 项降为 66 项，super_admin 绑定同步减少 1 条；服务启动的权限播种按 `permission_code` 判重且目录中不含 `game:list`，重启不会回灌。e2e 用例仅改示例字符串，断言逻辑不变。

### 清理积分规则路由的冗余 import（修改）

- **改了什么**：`admin/route/PointsRoutes.kt` 用 `import ...UpdatePointsRuleRequest` 替代 `call.receive` 处的全限定类名，同时删除未使用的 `ApiResponse` 导入。
- **原因**：全限定类名写法与其他路由不一致，且多余的 import 会干扰静态检查。
- **影响范围**：纯代码整洁性改动，编译产物与运行时行为不变。

### 小程序完善资料页手机号改为可选（修改）

- **改了什么**：
  1. `app/XianTong/miniprogram/pages/profile-edit/profile-edit.ts` 去掉 `serverPhone` 字段与「未授权手机号则禁止保存」的提交拦截，手机号回退为「服务端已绑定 → 微信授权号码」的展示兜底；保存后若仅缺手机号，提示由「资料已保存，仍缺手机号」改为「资料已保存，授权手机号后可领积分」。
  2. `profile-edit.wxml` 底部提示文案同步为「真实姓名、性别和年龄为必填项。手机号可选，点击手机号完成微信授权绑定后可领取完善资料积分」。
  3. `app/XianTong/project.config.json` 开启 `minified` 并补 `isGameTourist: false`（微信开发者工具生成，`appid` 保持 `wxfeb7fa172e91e2e5` 不变）。
- **原因**：此前未完成手机号授权时无法保存姓名/性别/年龄，资料无法落库；而手机号在业务上只影响完善资料积分领取，不应阻断基础资料保存。
- **影响范围**：仅小程序完善资料页交互与提示文案，后端更新资料接口与积分完善度判定口径未变（仍按姓名/手机号/性别/年龄 4 项判断，缺手机号则跳过分领取积分）。

### 角色管理权限分组标题改为中文（修改）

- **改了什么**：
  1. `admin/dto/response/UserResponses.kt` 的 `PermissionGroup` 增加 `moduleName` 字段（分组中文名，注释标明仅供展示）。
  2. `admin/service/AdminRoleService.kt` 新增文件级映射表 `MODULE_NAMES`（dashboard→数据看板、appointment→预约管理、customer→客户运营、consumption→消费管理、recharge→充值会员、notification→通知管理、clinic→门店管理、department→科室管理、doctor→医生管理、coupon→优惠券、points→积分管理、referral→推荐活动、content→小程序内容、audit→审计日志、config→系统配置、menu→菜单管理、role→角色管理、user→管理员账号），`getAllPermissions()` 分组时填充，未收录模块回落为原值。
  3. `client/apps/web-antd/src/views/system/role/form-modal.vue` 的权限树分组标题由 `g.module` 改为 `g.moduleName || g.module`。
- **原因**：权限树的叶子节点（`permission_name`）本就是中文，但分组标题直接用了数据库 `module` 的英文代码，导致「新建/编辑角色 → 权限分配」出现 dashboard、recharge 等英文分组。
- **影响范围**：仅 `/api/admin/roles/permissions` 的响应多一个展示字段与角色弹窗的标题展示；`module` 仍保留英文原值作为分组键与权限码命名空间，权限勾选与提交逻辑不变。需重启后端并重发管理端产物后生效。

### 修复编辑类接口请求体缺字段导致的 400（修复）

- **改了什么**：
  1. 可空字段统一补 `= null` 默认值，避免前端未发送该键时 kotlinx.serialization 抛 `MissingFieldException`（Ktor 包装后即 `Failed to convert request body to class ...`）：`AdminPointsService.kt` 的 `CreatePointsRuleRequest` / `UpdatePointsRuleRequest`（`unitDescription`、`dailyLimit`、`monthlyLimit` 及 `validityMonths`/`status`）、`BusinessResponse.kt` 的 `MedicalRecordUpdateRequest`（`diagnosis`、`treatmentPlan`）与 `RemarkUpdateRequest`（`remark`）、`UserCouponRoutes.kt` 的 `RedeemCouponRequest`（`appointmentId`）。
  2. 管理端提交前显式归一空值：`views/points/rule-modal.vue` 构造显式 payload（可选项 `?? null`），`views/appointment/detail-modal.vue` 的病历字段同样补 `?? null`。
  3. `AdminModule.kt` 的 `ContentTransformationException` 分支改为把 cause 链一并写入 WARN 日志；`common/logging/RequestLogging.kt` 新增 `Throwable.causeChainMessage()` 拼接 cause 链。
- **原因**：vben 表单的 `setValues` 走 `defu` 合并，源码对 `null` 直接 `continue`，编辑回填后可选项在表单里变成 `undefined`，`JSON.stringify` 再丢掉 `undefined` 键，请求体里就没有这些字段。kotlinx.serialization 规定「可空类型若无默认值仍算必填」，于是编辑积分规则（单位说明/每日上限/每月上限在库中为 NULL）必然 400；同类隐患还存在于新建积分规则、保存病历、客户备注与小程序核销优惠券。原 StatusPages 只记外层 message，看不出缺哪个字段。
- **影响范围**：仅请求体解析的容错与日志，不改变业务校验与落库逻辑；管理端需重新构建、后端需重新打包部署后生效。`user/service/AppointmentService.kt` 的 `CreateAppointmentRequest` 属内部构造类（路由实际接收的是已有默认值的 `CreateAppointmentRequestDto`），未改动。

## 2026-12-06

### 邀请分享链路打通并新增邀请落地页（新增）

- **改了什么**：
  1. `user/route/UserReferralRoutes.kt` 的 `shareLink` 由 `${base}?code=` 改为 `${base}?ref=`，与小程序码 scene（`ref=xxx`）、小程序 `app.ts` 的 `pendingReferralCode` 口径统一。
  2. `application-local.yaml` / `application-prod.yaml` 的 `referral.shareBaseUrl` 由固定空串改为 `"$?REFERRAL_SHARE_BASE_URL"`。此前环境变量虽在 `server.env` 中配置，但 yaml 未接线，实际一直读到空串并回落占位域名 `example.com`。
  3. 新增 `website/invite.html`：免登录邀请落地页，读取 `ref`（兼容旧链接 `code`），展示专属邀请码与一键复制、三步引导、同源拉取门店列表（接口失败回退静态五店文案）。
  4. 新增 `user/route/PublicReferralRoutes.kt` 公开接口 `GET /api/v1/public/referral/wechat-link?code=`：校验推荐码格式与存在性后换取微信 URL Link，成功缓存 25 天、失败缓存 10 分钟；`ReferralService` 补 `referralCodeExists()`。
  5. `common/wx/WechatMiniClient.kt` 新增 `generateUrlLink()`，调 `wxa/generate_urllink`（`path=pages/index/index`、`query=ref=<code>`、30 天有效），失败返回 null 不抛异常。
  6. 线上部署：jar 覆盖 `/www/jar/server-all.jar`，`invite.html` 发布到站点根，`server.env` 的 `REFERRAL_SHARE_BASE_URL` 指向 `http://39.97.234.241/invite.html`，重启 `dentalclinic.service`。
- **原因**：分享链接参数名与小程序消费端不一致，好友点开链接后推荐码在小程序侧被丢弃；同时 `shareBaseUrl` 从未真正被环境变量注入，邀请链接长期是死链。
- **影响范围**：仅邀请分享链路。**微信侧能力受限**：当前小程序为个人主体未认证，`generate_urllink` 返回 `85407 no scheme permission`、`getwxacodeunlimit` 返回 `85412 personal entity not verified`，落地页已降级为「复制邀请码 + 搜索小程序」引导，`available=false`；完成企业主体认证后同一条链路自动生效，无需再改代码。小程序端无需改动，URL Link 的 `query` 落到 `pages/index/index?ref=` 后由 `app.ts` 登录后自动绑定。

## 2026-12-01

### 首页 meta 描述本地化并清理过期产物（修改）

- **改了什么**：
  1. `client/apps/web-antd/index.html` 的 `meta description` 由模板原句 `A Modern Back-end Management System` 改为「DentalClinic 口腔诊所管理后台」，并重新构建产物。
  2. 删除改名前的过期产物：`client/playwright-report/`、`client/test-results/`、`client/.auth/admin-session.json`（Playwright 登录态快照，下次 `test:e2e` 由 global-setup 自动重建），清空 `panel/XianTong/logs/frontend.log`。
- **原因**：站点描述仍是模板英文文案；上述产物含改名前的 `Nova BI` 文案，且均已在 gitignore 中，属历史垃圾。
- **影响范围**：仅首页 meta 描述与本地清理，不涉及业务逻辑；被清理的测试目录会在下次运行测试时重新生成。

### 管理端应用名被本地缓存覆盖（修复）

- **改了什么**：
  1. `packages/@core/preferences/src/preferences.ts` 的 `initPreferences` 在合并缓存与初始配置后，强制以构建期配置覆盖 `app.name`，避免 localStorage 中持久化的旧品牌名继续生效。
  2. 重新生成 `internal/vite-config` 的 tsdown 桩产物（`dist/index.mjs`）。该包对外导出的是 `dist`，不改前源码里的版权头、PWA 描述、启动打印仍编译进旧品牌名。
  3. 重新构建管理端并部署到 `39.97.234.241`：旧站点备份为 `/www/backup/web_20261201_1946.tar.gz`，覆盖 `/www/wwwroot/dentalclinic` 并 `chown -R www:www`。
- **原因**：偏好设置持久化在浏览器 localStorage，`defu` 合并时缓存优先于初始配置，导致上一轮改名后侧边栏仍显示 `Nova BI Admin`；同时构建链路走的是 `@vben/vite-config` 的 `dist` 桩产物，源码改名未进入产物。
- **影响范围**：仅管理端应用名展示。线上已验证 `<title>DentalClinic</title>`、站点文件无 `Nova BI` 残留、`/api/v1/clinics` 正常；存量用户无需清缓存。

### 管理端应用名统一为 DentalClinic（修改）

- **改了什么**：
  1. `client/apps/web-antd/.env` 的 `VITE_APP_TITLE` 由 `Nova BI Admin` 改为 `DentalClinic`，同步更新默认可覆写偏好 `preferences/src/config.ts` 的 `app.name`、关于页 `about.vue` 的项目名、`index.html` 关键词与 PWA 描述。
  2. 构建链路兜底值同步：`internal/vite-config` 的 appTitle 默认值、打包版权头、启动信息打印配置。
  3. 模板遗留文案清理：`package.json` keywords、`README.md`、`scripts/vsh/README.md`、`playwright.config.ts`、e2e `e2e/system/config.spec.ts` 用例数据、preferences 快照 `config.test.ts.snap`。
  4. `constants/vben.ts` 中指向 `vben.pro` 的注释由「Nova BI Admin 首页地址」改为「Vben 官方演示站点地址」，避免把模板官方站误标为项目站。
- **原因**：管理端基于 vue-vben-admin 模板二次开发，`Nova BI` 为模板历史遗留品牌名，与实际应用名 `DentalClinic` 不符，导致浏览器标题、左侧菜单、登录页均显示错误名称。
- **影响范围**：仅管理端文案与品牌标识，不涉及业务逻辑；`VITE_APP_TITLE` 在构建时注入，线上需重新构建后生效；`vben` 包名、Logo、文档链接等模板品牌未改动。

### 部署说明按线上实况重写（修改）

- **改了什么**：
  1. `doc/部署说明.md` 从通用模板改为与实际服务器一致的版本：后端端口 8080 → 8090（8080 被 searxng 占用），站点目录 `/var/www` → `/www/wwwroot/dentalclinic`，配置目录改为宝塔的 `/www/server/panel/vhost/nginx/`。
  2. 补齐实测环境参数：Alibaba Cloud Linux 3、JDK 21（`/www/server/java/jdk-21.0.13.1`）、PostgreSQL 18.7（`/www/server/pgsql`）、Redis（`/www/server/redis`）、Nginx 1.30.7。
  3. 新增覆盖导入流程（备份 → `DROP SCHEMA public CASCADE` + `AUTHORIZATION dental_clinic` → 业务账号导入），并标注 `sudo` 下需写全 psql 路径、业务表名为单数 `clinic`。
  4. 启动方式改为实测方案：`dentalclinic.service` + `start.sh`（`APP_ENV=local`、`-config=application-local.yaml`、`-Xmx768M`），并说明为何不复用宝塔 Java 项目生成的 `spring_DentalClinic`（其环境文件为空，`server.env` 不会被加载）。
  5. 常见问题新增 4 条实测坑：8080 端口占用、`phpfpm_status.conf` 的 `server_name 127.0.0.1` 抢占 default_server 导致内网验证 404、旧服务被启用后跑回旧 jar、环境变量改了不生效。
  6. 新增「当前部署清单」章节，记录目录、服务名、端口、日志、备份位置与临时 SSH 公钥移除命令。
- **原因**：文档原为通用模板，路径、端口、服务名与线上实际不一致，照文档操作会与现有 searxng、宝塔 Java 项目、已有数据库 schema 属主冲突。
- **影响范围**：仅文档，不涉及代码逻辑；线上服务仍为 `dentalclinic.service`（8090，`APP_ENV=local`）。

### 环境变量模板补充高德 key（修改）

- **改了什么**：
  1. `.env.prod.example` 新增可选段 `AMAP_KEY`，注明服务平台必须选「Web服务」、缺失不影响启动。
  2. `.env.prod`（本地真实凭证，未入库）中的 `AMAP_KEY` 替换为 Web 服务类型的 key，供门店经纬度补全脚本使用。
- **原因**：门店坐标校准需要调用高德 Web 服务接口，原 key 为不匹配的平台类型（`USERKEY_PLAT_NOMATCH`）。
- **影响范围**：仅部署环境变量模板与本地凭证文件，不涉及代码逻辑。

### 门店经纬度按高德 Web 服务校准（修改）

- **改了什么**：
  1. 用高德 Web 服务接口（`v3/place/text` POI 搜索 + `v3/geocode/geo` 地理编码）解析 5 家门店坐标并写库：旗舰店 `35.962148,115.873848`（民生路328-330号，POI 精确命中）、文峰店 `36.054263,114.395399`（POI 精确命中）、龙安店 `36.098431,114.305824`（POI 命中「宪同口腔·龙安区」）、孙口店 `35.969067,115.874124`（孙口镇中心）、阳谷寿张店 `36.021287,115.854980`（寿张镇中心）。
  2. 同步 `demo-data.sql`、`test-data.sql`、`mockData.ts`、`TEST_DATA_GUIDE.md`。
  3. 高德 Web 服务 key 仅写入本地 `.env.local` 的 `AMAP_KEY`，不进入版本库。
- **原因**：原坐标是县/镇中心近似值，与街道级地址偏差较大，距离与排序不准。
- **影响范围**：门店经纬度数据；小程序距离计算改为按门牌级坐标，台前两家门店距离相近（同一镇内约 800 米）。

### 门店地址细化为公开详细地址（修改）

- **改了什么**：
  1. 赵西儒口腔旗舰店地址细化为「河南省濮阳市台前县孙口镇民生路328号（龙鼎御园东门南侧）」；文峰宪同口腔门诊部细化为「河南省安阳市文峰区弦歌大道与永明路交叉口佳田未来城商铺A-1-2号」；龙安宪同口腔诊所细化为「河南省安阳市龙安区文峰大道与梅东路交叉口东200米路南元泰园中园商铺1-01号」。
  2. 赵氏精工齿科·孙口店、阳谷寿张店未检索到公开详细地址，暂保持区县级地址。
  3. 同步更新 `demo-data.sql`、`test-data.sql`、`mockData.ts` 与 `TEST_DATA_GUIDE.md`。
- **原因**：区县级地址无法用于导航与精准距离计算，公开渠道（企业工商信息、政府辐射安全许可台账、地图黄页）可检索到上述三家门店的街道级地址。
- **影响范围**：仅门店地址文案；经纬度仍为县/镇中心级近似值，待高德 POI 接口回填后修正。

### 门店补充经纬度恢复距离展示（修改）

- **改了什么**：
  1. 为 5 家门店补入县/镇中心级近似坐标（GCJ-02）：赵西儒口腔旗舰店 `35.9706,115.8716`、文峰宪同口腔门诊部 `36.0997,114.3931`、龙安宪同口腔诊所 `36.0763,114.3232`、赵氏精工齿科·孙口店 `35.9400,115.8500`、阳谷寿张店 `36.0200,115.8200`。
  2. `demo-data.sql`、`test-data.sql` 门店播种同步写入经纬度，新建库即带坐标。
  3. 小程序 `mockData.ts` 门店模拟数据同步坐标，mock 模式下同样可计算距离。
- **原因**：上一轮门店替换时经纬度置空，`mapClinicForDisplay` 在门店坐标无效时不输出 `distanceText`，首页与预约页门店卡片缺少距离信息。
- **影响范围**：仅门店展示数据；距离由小程序根据用户定位实时计算并参与排序，门店坐标精确度影响距离数值（近似坐标误差在几公里内，可在管理端修正）。

### 门店信息替换为真实连锁门店（修改）

- **改了什么**：
  1. 本地 `clinic` 表按官网门店信息原地改名，保留主键与预约/消费/充值/医生/管理员授权等关联：赵西儒口腔旗舰店、文峰宪同口腔门诊部、龙安宪同口腔诊所、赵氏精工齿科·孙口店、阳谷寿张店；多余的历史测试门店置为停用。
  2. 缺失字段统一占位：电话 `400-000-0000`、营业时间 `08:30-18:00`（周一至周日），经纬度置空，前端不再展示距离。
  3. `demo-data.sql`、`test-data.sql` 门店播种同步为 5 家真实门店，并同步科室筛选名单、医生-门店关联、预约/消费/站内消息中的门店名引用。
  4. 小程序 `mockData.ts` 门店基础数据及预约、消费、就诊记录的门店名同步替换，医生坐诊门店补充第 5 家门店。
  5. `TEST_DATA_GUIDE.md` 门店表格与 `doc` 下就诊记录、消费记录相关示例 JSON 的门店名、地址同步更新。
- **原因**：本地数据库与各类种子/示例数据仍为北京测试门店，与品牌真实门店（两城五店）不一致。
- **影响范围**：仅门店展示类数据；接口与数据结构不变，业务单据因原地改名不受影响。小程序 TypeScript 类型检查通过。

## 2026-11-30

### 小程序首页视觉与登录入口优化（修改）

- **改了什么**：
  1. 首页用户卡片与个人中心身份卡统一为蓝色渐变、圆形头像、会员等级和余额布局，并增加右上角装饰光斑。
  2. 未登录状态改为同尺寸身份卡，展示欢迎语、登录提示与微信登录按钮；登录失败原因直接在卡片内展示，登录前后页面高度保持稳定。微信登录按钮增加 `size="mini"`，并用 `button.guest-login-btn` 的高优先级样式强制限定宽高，避免被原生按钮默认宽度覆盖。
  3. 医院简介摘要压缩为两行，核心亮点改为图标与名称同行展示，压缩卡片高度并改善小屏阅读。
  4. 快捷服务改为等宽排列并增加单行截断；附近门诊将距离、营业状态移动到店名右侧，营业日与营业时间合并展示。
- **原因**：首页原有用户卡片与个人中心视觉不一致，未登录提示占位突兀；医院简介和门诊列表信息层级偏散，在小屏设备上占用空间较多。
- **影响范围**：小程序首页模板、样式及门店展示映射逻辑；接口与数据结构不变。

### 小程序预约流程与门店展示统一（修改）

- **改了什么**：
  1. 预约页增加完整流程头部、当前步骤进度、返回上一步及选中门诊/科室/医生上下文，科室、医生和时段加载过程补充加载态与空状态。
  2. 时段选择改为 7 天日期卡片与上午/下午/晚间分组，日期请求并行执行，单日失败不影响其他日期展示。
  3. 首页与预约页抽用 `mapClinicForDisplay`、`sortClinicsByDistance` 统一门店名称、地址、营业日、营业时间、距离、营业状态及图片处理逻辑，门店列表布局同步收敛。
- **原因**：预约页信息层级较弱、时段查找效率低；同一门店在首页和预约页展示口径不一致，容易造成用户误解。
- **影响范围**：小程序首页与预约页的门店展示、预约步骤交互和时段选择逻辑；后端接口与数据结构不变。

### 小程序优惠券、消息中心及表单交互优化（修改）

- **改了什么**：
  1. 优惠券操作区移动到优惠券右侧并垂直居中；未使用优惠券不再重复展示“未使用”标签，仅保留“去使用”按钮。
  2. 消息中心仅在“全部”Tab 展示消息分类标签；“系统通知”“消费提醒”“活动消息”分类 Tab 内不再重复展示对应分类，加载骨架中的分类占位同步隐藏。
  3. 编辑资料页手机号改用普通文本展示，复用输入框内容区与右对齐排版，使昵称、真实姓名和手机号右边缘一致。
  4. 充值提交按钮改为 `view + flex` 布局，保证按钮文字水平、垂直居中；同时补充提交中防重复点击保护。
- **原因**：优惠券和消息分类在筛选场景下存在重复信息；手机号禁用输入框与普通表单项排版不一致；原生按钮行高导致充值按钮文字垂直居中不稳定。
- **影响范围**：仅小程序页面模板、样式及相关页面内交互逻辑，接口与后端数据结构不变。小程序 TypeScript 类型检查通过。

## 2026-11-27

### 修复后台上传目录定位导致图片 404（修改）

- **改了什么**：`FileUploadService` 的上传目录改为按 `UPLOAD_DIR` 环境变量 → classes 输出目录反推的 server 模块目录 → `user.dir` 的顺序解析，不再直接使用 `user.dir + "/uploads"`。
- **原因**：从仓库根目录用 IDE 启动后端时，上传目录会落到根目录下空的 `uploads`，导致 `GET /api/v1/files/{name}` 对已有图片返回 404，小程序轮播图、头像等加载失败。
- **影响范围**：从 server 模块或 `gradlew :server:run` 启动行为不变；IDE 从仓库根启动也能正确读取 `server/uploads`；生产环境可用 `UPLOAD_DIR` 显式指定目录。

## 2026-11-25

### 小程序头像改为本地缓存、只读且不再上传（修改）

- **改了什么**：
  1. 登录时把微信授权拿到的头像 URL 写入本地缓存 `wechatAvatar`；首次在编辑资料页可通过 `chooseAvatar` 选择头像，用 `FileSystemManager.saveFile` 保存到小程序本地文件目录（`USER_DATA_PATH`），路径写入本地缓存 `localAvatarPath`，之后头像行只读、不允许再次修改。
  2. 头像展示统一收敛到 `app.getAvatarUrl()`：本地头像 → 微信登录头像 → 服务端历史头像 → 包内默认图 `/images/avatar.jpg`；首页、我的、编辑资料页全部改用该优先级，并移除 `/files/upload` 头像上传调用与 `updateProfile` 的 `avatar` 字段提交。
  3. 启动时恢复头像缓存，本地文件被系统清理时自动丢弃缓存并回退；登出时清除头像缓存并删除本地头像文件。
- **原因**：头像对后台业务无影响，上传只会增加服务器存储与带宽成本；按要求改为读取微信头像后本地缓存，且不允许编辑修改。
- **影响范围**：仅小程序端。后端接口与数据结构不变，历史已上传头像仅作兜底展示；换设备/清缓存/重装后需重新设置头像。完善资料积分仍按姓名、手机号、性别、年龄判定，不受影响。

### 生产部署文档、环境变量模板与数据库初始化脚本（新增）

- **改了什么**：
  1. 新增 `doc/部署说明.md`：部署拓扑、环境要求、Server 打包与启动、systemd 托管、Client 构建与 Nginx 配置、验证清单、升级与回滚。
  2. 新增 `server/.env.prod.example`（仅空值占位），`server/.gitignore` 忽略真实 `.env.prod`。
  3. `application-prod.yaml` 新增 `redis` 配置段，支持 `REDIS_HOST/REDIS_PORT/REDIS_DATABASE/REDIS_PASSWORD` 环境变量注入，未设置时回落 `localhost:6379/0` 且无密码。
  4. 新增 `server/scripts/deploy-db.sh`：创建数据库账号与库并导入 schema，密码交互输入，不落盘。
  5. `doc/db-backup/` 仅提交建表结构 `*_schema.sql`；含真实业务数据的 `*_data.sql` / `*_full.sql` 已加入 `.gitignore`。
  6. 构建版本由 `1.0.0-SNAPSHOT` 调整为 `1.0.0`。
- **原因**：上线需要可复现的部署流程与配置清单；管理端登录强依赖 Redis，生产环境需可注入连接参数，且真实凭证与业务数据不能进入版本库。
- **影响范围**：仅文档、配置模板与构建版本号，接口行为不变。生产启动仍由 `StartupPreflight` 校验必填项，缺项直接阻断。

### 预约接口协程取消异常修复（修复）

- **改了什么**：`UserAppointmentRoutes` 在签到请求体解析失败时，若异常为 `CancellationException` 先 `currentCoroutineContext().ensureActive()` 再继续处理；`when (val result = ...)` 收敛临时变量。
- **原因**：直接捕获 `Exception` 会把连接断开、请求超时等触发的协程取消一并吞掉，导致已取消的请求继续写响应，日志中出现无意义的取消异常。
- **影响范围**：仅异常分支行为，正常签到与日期校验响应不变。

### 后端请求日志插件与关键链路日志补全（新增）

- **改了什么**：
  1. 引入 `ktor-server-call-logging`，新增 `common/logging/RequestLogging.kt`：每个请求分配或沿用 `X-Request-Id`（格式合法才复用，否则生成 UUID），写入响应头并注入 MDC；完成后输出「方法 路径 状态码 耗时 客户端 IP 操作者」；对 token/code/phone 等敏感 query 参数打码，跳过静态资源。
  2. `configureRouting()` 安装该插件；`UserJwtAuthPlugin` 新增 `userIdOrNull()`，供日志读取操作者而不抛异常。
  3. `logback.xml` 改为控制台 + 滚动文件：`logs/server.log`（单文件 50MB、按天滚动、保留 14 天、上限 500MB）、`logs/error.log`（WARN 及以上、保留 30 天），文件写入走异步 appender；日志格式加入 `%X{requestId}`；`LOG_DIR` / `LOG_LEVEL` 可用环境变量覆盖。
  4. 管理端 StatusPages 兜底异常日志补充请求方法、路径与 requestId。
  5. 补齐关键链路日志：管理端登录四类失败原因、微信登录结果（是否新用户/是否授权手机号）、补绑手机号、预约创建与取消失败/成功、签到成功与门店码无效、消费支付发起与模拟结算、充值下单。
- **原因**：此前没有请求级日志与追踪 ID，客户端报错时无法与日志对应；登录、预约、支付等关键链路缺少入口/出口日志，排查只能依赖堆栈猜测。
- **影响范围**：仅日志输出，接口与业务行为不变。日志默认写入进程工作目录下的 `logs/`（`gradlew :server:run` 为 `server/logs/`），已在根 `.gitignore` 忽略；调整路径或级别请设置 `LOG_DIR` / `LOG_LEVEL`。注意：query 仅对已知敏感键打码，新增接口不要通过 query 传凭证。

## 2026-11-23

### 删除 user.primary_clinic_id 列（修改）

- **改了什么**：`AdminTables.Users` 移除 `primaryClinicId` 列定义；`SchemaMigration` 新增 `migrateDropPrimaryClinicId()`，启动时幂等执行 `ALTER TABLE "user" DROP COLUMN IF EXISTS primary_clinic_id`；移除历史回填中依赖该列的 `legacy_primary` 兜底 SQL；`demo-data.sql` 去掉该列并改为写入 `customer_clinic_relation`。
- **原因**：阶段 4 已完成读口径切换，客户归属单一门店的字段不再有读写方，保留会成为死数据并误导后续维护。
- **影响范围**：升级后首次启动会永久删除该列，原归属信息不可恢复（客户-门店的首访/最近到访事实已在 `customer_clinic_relation` 中保留）；升级前请确认数据库已备份。

### 移除客户「归属门店」，改为客户-门店业务关系（修改）

- **改了什么**：
  1. 新增 `customer_clinic_relation` 表（`user_id + clinic_id` 唯一），记录首次/最近到店、预约与消费次数、消费金额、来源；由 `AdminTables.kt` 定义、`AdminModule.kt` 建表，`SchemaMigration.migrateCustomerClinicRelations()` 首次启动时按预约/消费/充值回填，并以 `user.primary_clinic_id` 兜底历史客户。
  2. 新增 `CustomerClinicRelationService.touch()`，在用户端预约创建、管理端代客预约、消费结算、充值成功后与业务数据同事务写入关系。
  3. 读口径切换：`ClinicScopeGuard` 客户范围、客户列表门店筛选与详情关联门店、看板新客/客户来源/等级/留存/推荐、积分兑换核销与待核销列表全部改读关系表；积分兑换改为全局口径，不校验门店。
  4. 删除 `PUT /api/admin/customers/{id}/clinic` 及「调整归属门店」弹窗/API；资料接口不再读写 `primaryClinicId`，完善资料积分不再要求门店。
  5. 小程序资料页删除门店 picker、`primaryClinicId` 与全局 `clinicId` 字段；充值不再传门店，由后端按最近到店/默认营业门店解析。
- **原因**：业务上整个医院是一个整体，门店只是就诊地点，客户不归属单一门店；原 `user.primary_clinic_id` 既承担用户自选又承担管理端数据隔离，无法表达跨店就诊。
- **影响范围**：客户数、新客数改为「首次到店」口径，同一客户可计入多家门店，看板数字会跳变；从未到店客户不再出现在单店客户列表；`user.primary_clinic_id` 暂保留，阶段 5 清理。旧版小程序仍传 `primaryClinicId` 不会报错（全局 `ignoreUnknownKeys`）。

### 微信一键登录错误码细分（修改）

- **改了什么**：
  1. `common/wx/WechatMiniClient.kt`：`WechatApiException` 新增 `errcode` 字段，`code2session`、`getuserphonenumber`、`access_token` 三类微信调用失败时把微信原始错误码一并抛出，网络层失败保持为 null。
  2. `user/route/UserApiErrors.kt`：新增 `translateWechatLoginError`，把微信错误码翻译成 C 端可理解的业务码与文案——40029/40163（code 无效或已使用）回 400「登录凭证已失效，请重新点击登录」；45011（频率限制）回 429「操作过于频繁，请稍后再试」；40013/40125/40164（appId/appSecret 配置错误、IP 未白名单）回 500「微信登录服务配置异常，请联系客服」；其余仍走原通用兜底。
  3. `user/route/UserAuthRoutes.kt`：`/auth/wechat-login` 的异常兜底改用 `translateWechatLoginError`，保留原唯一约束冲突、请求体非法的翻译逻辑。
- **原因**：本地 `WECHAT_APP_SECRET` 失效（微信返回 `40125 invalid appsecret`）时，接口统一回 500「登录失败，请稍后重试」，用户与前端都无法判断是凭证过期、重复点击还是服务配置错误，只能盲目重试。
- **影响范围**：仅 `POST /api/v1/auth/wechat-login` 的错误响应码与文案；成功路径、`/auth/refresh`、`/auth/bind-phone` 不变。注意：若配置的 AppSecret 仍然错误，登录依旧失败，需在微信公众平台重置后更新 `server/.env.local`。

### 新增本地一键启动脚本（新增）

- **改了什么**：
  1. 新增 `panel/XianTong/start-local.sh`：检测 8080/5666 端口，已监听的服务直接复用；后端复用 `server/run-local.sh`（自动加载 `server/.env.local`），前端执行 `pnpm -F @vben/web-antd run dev`；日志写入 `panel/XianTong/logs/{backend,frontend}.log`，监听进程 PID 写入同目录 `*.pid`；启动后按端口探活并打印管理端地址与当前局域网地址。
  2. 参数：`--backend-only` / `--frontend-only` 单端操作，`--restart` 先停后启，`--help` 打印用法。
  3. `--restart` 只停止 PID 文件记录且进程树匹配的服务；端口被非本项目进程占用时提示并跳过，不误杀。
  4. 新增 `doc/本地启动脚本使用说明.md`，覆盖前置依赖、首次准备、参数、常用场景、日志与 PID、排障。
  5. 根 `.gitignore` 增加 `panel/XianTong/logs/`，避免 PID 文件入库。
- **原因**：本地联调需要分别手动启动前后端，容易漏加载 `.env.local`（导致能力误降级为 mock）或撞端口；改代码后缺少便捷的重启方式；内网 IP 变化后难以确认小程序该指向哪个地址。
- **影响范围**：仅新增脚本与文档，无运行时行为变化。

### 小程序接口地址配置补注释与调试日志（修改）

- **改了什么**：`app/XianTong/miniprogram/utils/request.ts` 中 `API_ORIGIN` 保持 `http://localhost:8080`（模拟器可用），注释补充「真机调试改为电脑局域网 IP」；新增 `console.log('[Config] API_ORIGIN:', API_ORIGIN)` 便于真机确认实际请求地址。
- **原因**：真机预览时 localhost 指向手机自身，排查联调问题时需要快速确认小程序当前使用的后端地址。
- **影响范围**：仅开发期配置常量和日志，`USE_MOCK` 仍为 `false`；上线前需切换为生产 HTTPS 域名。

### 小程序首页门店加载与距离计算重构（修改）

- **改了什么**：`app/XianTong/miniprogram/pages/index/index.ts` 的 `loadClinics` 改为先渲染服务端门店数据、再异步补充定位距离，避免定位授权阻塞列表首屏；抽出 `mapClinics` 统一映射门店字段并计算距离，坐标无效时置空、距离收敛为非负有限数，缺失距离时回退服务端值；排序在距离相同时保持服务端原顺序。
- **原因**：原先 `getClinics` 与 `getCurrentLocation` 用 `Promise.all` 并发，定位授权弹窗会拖慢门店展示；`hasCoordinates` 布尔值配合非空断言易在坐标缺失时产生无效距离。
- **影响范围**：仅小程序首页「附近门诊」列表的渲染时机与距离计算；接口不变。

## 2026-11-22

### 管理端优惠券定向发放、扫码核销与统计（新增）

- **改了什么**：
  1. 后端 `AdminCouponService` 新增 `grantCouponsToUsers`（目标用户去重、校验模板状态/有效期/库存，发放后累加 `issuedQuantity`，支持部分失败返回失败用户）与扫码核销逻辑（条件更新 `user_coupons.status=used` 防止并发重复核销，原子累加 `usedQuantity`）。
  2. 后端 `CouponRoutes` 新增 `POST /api/admin/coupons/grant`、`POST /api/admin/coupons/scan-redeem`、`GET /api/admin/coupons/statistics`，统一受 `coupon:manage` 权限约束。
  3. 前端新增 `coupon/grant-modal.vue`（选模板 + 多选客户，至少一名客户）、`coupon/redeem-modal.vue`（`qrData` 必填，成功展示券名与优惠金额）、`coupon/statistics.vue` 统计页；`coupon/index.vue` 增加「定向发券 / 扫码核销 / 统计」入口及行内「发券」；`coupon/record.vue` 增加扫码核销入口；`api/coupon.ts` 补充对应方法。
  4. 菜单种子 `DataSeedService` 新增「优惠券统计」菜单（`/coupon/statistics`，`coupon:view`）并加入 super_admin 路由白名单。
- **原因**：管理端此前只能创建模板、查看记录，缺少补发券、线下扫码核销和数据统计入口。
- **影响范围**：新增接口与页面，不影响原有模板 CRUD 与推广码逻辑；统计菜单需重新登录或等待菜单同步后可见。

### 客户归属门店调整（新增）

- **改了什么**：
  1. 后端新增 `PUT /api/admin/customers/{id}/clinic`（`customer:update`），请求体 `CustomerClinicChangeRequest(clinicId, reason)`；`CustomerService.changePrimaryClinic` 校验 ClinicScope 后更新归属门店，写入审计日志（操作人、IP、UA）并通知客户。
  2. 前端新增 `customer/clinic-modal.vue`：目标门店下拉禁用当前门店、仅显示启用门店，调整原因必填且最多 500 字；`customer/index.vue` 增加「调整门店」入口；`api/customer.ts` 新增 `changeCustomerClinic`。
- **原因**：客户跨店流转此前只能改库，缺少带原因与审计痕迹的管理入口。
- **影响范围**：仅管理端新增操作；客户原有预约/消费记录不迁移，后续新数据按新门店权限展示。

### 排班支持编辑并回显时段时长（新增）

- **改了什么**：
  1. 后端新增 `PUT /api/admin/schedules/{id}`（`doctor:update`，受 ClinicScope 约束）；`ScheduleResponse` 增加 `slotDuration` 字段。
  2. 前端 `schedule/form-modal.vue` 改为一套表单复用新建/编辑，起止时间改用 `TimePicker`（`HH:mm`）并在编辑时回填 `slotDuration`；`schedule/index.vue` 增加「编辑」按钮与「时段时长」列；`api/schedule.ts` 新增 `updateSchedule`。
- **原因**：此前排班只能删除重建，且列表看不到时段时长。
- **影响范围**：排班列表接口返回新增字段（向后兼容）；新建流程不变。

### 门诊营业日区间展示修复（修复）

- **改了什么**：`views/clinic/index.vue` 营业日展示改用区间文案（如「周一至周五」），空数据返回「未设置」，星期编号越界回退为「星期N」，排序改用 `toSorted` 避免原地修改源数组。
- **原因**：原实现直接按下标取星期名，空数据与越界值会显示 `undefined`，原地 `sort` 还会副作用修改源数组。
- **影响范围**：仅门诊列表展示层，无接口变化。

### 会员年度复评逻辑补齐单测（修改）

- **改了什么**：`MemberLevelReviewService` 按上一年「成功且已支付」的消费汇总计算，低于当前等级门槛 50% 时触发降级，保留最低等级并做幂等处理，同时更新 `lastYearConsumption` 并发送通知；新增 `MemberLevelReviewServiceTest.kt` 覆盖支付状态过滤与降级判定。
- **原因**：年度复评涉及金额与等级变更，缺少单测保护，支付状态过滤一旦回归会误降级。
- **影响范围**：仅每年 1 月 1 日 00:35 的复评任务及其测试，无接口变化。

## 2026-11-20

### 小程序资料保存后回读校验（新增）

- **改了什么**：`app/XianTong/miniprogram/pages/profile-edit/profile-edit.ts` 新增 `verifyProfileSaved(submitted)`，在 `updateUserProfile` 成功后重新调 `GET /profile/me`，逐项比对本次提交的 `nickname` 与 `avatar` 是否已落库；一致打 `console.log`、不一致打 `console.error` 并输出「提交值 vs 服务端值」差异；回读异常只 `warn`，不反推保存失败。仅 `envVersion !== 'release'`（开发版/体验版/真机调试）执行，线上跳过。
- **原因**：头像昵称授权改成 `chooseAvatar` + `type="nickname"` 后，需要一条可观测的闭环证据确认「授权 → 上传 → 上报 → 落库」，否则只能靠肉眼判断页面是否回显。
- **影响范围**：仅编辑资料页保存流程；线上无行为变化。回归：小程序 `npm run typecheck` 通过。

### 小程序授权成功上报手机号昵称（后端：登录响应回带手机号 + 授权绑定手机号接口）

- **改了什么**：
  1. `server/src/main/kotlin/user/service/UserAuthService.kt`：`WechatLoginResponse` 增加 `phone` 字段，`wechatLogin` 把本次解密得到的手机号回带给前端；新增 `bindPhone(userId, phoneCode)`，复用 `resolvePhone` 换取手机号后加密落库（支持补绑与换绑）；`resolvePhone` 日志改为通用文案（登录与重新授权共用）。
  2. `server/src/main/kotlin/user/route/UserAuthRoutes.kt`：`WechatLoginResponseDto` 增加 `phone` 字段并在登录响应中回填；新增鉴权路由 `POST /api/v1/auth/bind-phone`（`userAuthenticated` 保护，传 `phoneCode`），换取失败返回 400，号码被占用由 `cuser_uk_phone_hash` 唯一约束兜底翻译成 409；新增 `BindPhoneRequest` DTO。
- **原因**：登录接口此前不回带手机号，前端 `globalData.wechatPhone` 登录后始终为空，编辑资料页只能再发一次 `/profile/me` 兜底；且登录时取消手机号授权后没有任何入口补绑或换绑手机号。
- **影响范围**：`POST /auth/wechat-login` 响应体新增可选 `phone` 字段（向后兼容）；新增 `POST /auth/bind-phone` 需登录态。回归：`:server:compileKotlin` 零错误。

### 小程序授权成功上报手机号昵称（前端：头像昵称填写能力 + 重新授权手机号入口）

- **改了什么**：
  1. `app/XianTong/miniprogram/utils/api.ts`：新增 `bindPhone(phoneCode)` 调 `POST /auth/bind-phone`（需登录态）。
  2. `app/XianTong/miniprogram/pages/profile-edit/profile-edit.ts`：头像选择改为 `<button open-type="chooseAvatar">` 回调上传（取 `e.detail.avatarUrl`），取代 `wx.getUserProfile`/`wx.chooseMedia` 的匿名兜底；新增 `onReauthorizePhone` 调 `bindPhone`，成功后同步全局态 `wechatPhone` 与本页展示。
  3. `app/XianTong/miniprogram/pages/profile-edit/profile-edit.wxml`：头像行接入 `chooseAvatar`、昵称输入加 `type="nickname"` 唤起微信昵称填写、手机号行新增「重新授权」按钮；底部提示文案同步更新。
  4. `app/XianTong/miniprogram/pages/profile-edit/profile-edit.scss`：新增 `.avatar-pick-btn`/`.phone-cell`/`.reauth-phone-btn` 样式，重置 `<button>` 默认外观使其融入表单行。
  5. `app/XianTong/miniprogram/pages/index/index.ts`：`syncWechatProfile` 跳过匿名占位昵称「微信用户」（新版微信 `getUserProfile` 不再返回真实昵称），避免把占位符写入库；新用户登录成功后引导跳转编辑资料页完善头像昵称。
  6. `app/XianTong/miniprogram/app.ts`、`typings/index.d.ts`、`pages/profile/profile.ts`、`pages/profile-edit/profile-edit.ts`：新增 `wechatNickname` 全局态及读取优先级（服务端 > 微信登录昵称 > 手机号后 4 位），「我的」页昵称展示优先取服务端 `nickname`。
- **原因**：新版微信 `wx.getUserProfile` 不再弹窗、返回匿名「微信用户」与默认灰头像，导致上报的昵称/头像无意义；登录取消手机号授权后无法补绑。
- **影响范围**：C 端登录、编辑资料、我的页；接口字段均为可选新增，向后兼容。回归：小程序 `npm run typecheck` 通过。

### 修复 C 端门店经纬度与营业日显示异常

- **改了什么**：
  1. `app/XianTong/miniprogram/utils/util.ts`：`formatBusinessDays` 将连续营业日合并为区间（`1,2,3,4,5,6` → 「周一至周六」、全周 → 「每天」）；新增 `isValidCoordinate` 过滤空值、非有限值、`(0,0)` 与境外坐标；`getCurrentLocation` 在定位坐标无效时按未定位返回 `null`。
  2. `app/XianTong/miniprogram/utils/api.ts`：`getDoctorSlots` 增加可选 `clinicId` 参数。
  3. `app/XianTong/miniprogram/pages/appointment/appointment.ts`：距离仅在定位与门店坐标均有效时计算，否则隐藏；时段查询透传 `clinicId`，由后端按门店营业日/营业时间过滤。
  4. `app/XianTong/miniprogram/pages/index/index.ts`：首页门店距离同样使用 `isValidCoordinate`，避免无效坐标参与计算与排序。
  5. `panel/XianTong/client/apps/web-antd/src/views/clinic/index.vue`：管理端门诊列表营业日文案同步为区间合并，与 C 端一致。
- **原因**：微信开发者工具默认定位为 `(0,0)`，与北京门店坐标算出的距离达上万公里；C 端营业日逐项罗列不易读；预约页取时段未带门店 ID，闭店日仍显示可约，与后端校验口径不一致。
- **影响范围**：仅 C 端展示与时段查询参数、管理端门诊列表文案，接口字段不变（`clinicId` 为可选）。回归：门店 2（周一至周五营业）周六时段返回空、不带 `clinicId` 仍返回时段；小程序 `npm run typecheck` 通过。

### 手机号加密存储与安全回归

- **改了什么**：
  1. 新增 `common/security/PhoneCipherService.kt`：手机号归一化、AES-256-GCM 加密、HMAC-SHA256 盲索引、解密与兼容读取；密文损坏时不回退明文。
  2. `common/config/SchemaMigration.kt` 为 `user` 表补 `phone_hash` 列与唯一索引（存在重复时跳过建索引并告警），启动时把历史明文手机号迁移为密文。
  3. `common/config/StartupPreflight.kt` 增加生产环境密钥预检：`security.phoneEncryptionKey` / `security.phoneBlindIndexKey` 缺失时阻断启动。
  4. `UserAuthService`、`UserProfileService` 的手机号读写统一走加密服务；`application.yaml` 与 `.env.local.example` 增加两项空配置及生成说明。
  5. 新增 `SecurityRegressionTest.kt`，覆盖手机号归一化/加解密/盲索引、损坏密文、门店范围守卫与支付回调单号识别。
- **原因**：`user.phone` 此前明文落库，不符合个人信息加密要求；同时缺少上线前密钥校验，配置遗漏会在生产静默使用开发默认值。
- **影响范围**：登录、资料读取、资料修改的手机号链路；历史数据在启动时一次性迁移，接口返回仍为明文手机号。`:server:test` 全部通过。

### 四组功能专项测试缺陷修复

- **改了什么**：
  1. `UserCouponRoutes.kt` 新增 `CouponClaimDto/CouponRedeemDto/PromoClaimDto`，领券、核销、推广领券成功分支改用具名 DTO。
  2. 新增 `common/CouponUsageSupport.kt`，抽离预约下单/改约的优惠券占用、释放与校验逻辑，`CouponService`、`AppointmentService` 复用。
  3. `AppointmentService.kt` 新增 `parseBusinessDays/parseClock/clinicClosedReason`，`getAvailableSlots` 增加 `clinicId`，闭店日返回空时段；创建预约、改约校验门店营业日与营业时间。
  4. 爽约限制改为仅在阈值 `> 0` 时生效，`0` 表示关闭；`DataSeedService` 配置说明补充该口径。
  5. `UserReferralRoutes.kt` 推荐记录接口直接返回 `ReferralRecordsResponse`（含 `list/total/monthlyCount/summary/tierRewards`）。
  6. 按商圈补齐 6 家门店经纬度（数据修正，无代码变更）；`BusinessResponse.kt` 门店 DTO 补充 `businessDays/openTime/closeTime/latitude/longitude`。
- **原因**：专项测试发现领券/核销与推荐记录因 `mapOf` 无法序列化返回 400；营业日只展示未参与校验，闭店日仍可下单；爽约阈值 0 会拦截全部用户；门店坐标为空导致 C 端距离功能无数据。
- **影响范围**：C 端领券、核销、推荐页、预约与改约；管理端代客预约保持放行。回归：核销幂等、过期券提示、推荐页数据、闭店日时段为空与下单拒绝、阈值 0 可下单均验证通过；测试数据已清理，预约 14、审计 67 基线不变。

### 管理端看板、客户画像与门诊表单

- **改了什么**：
  1. `views/appointment/board.vue` 本周看板按天展开预约，补充状态统计与排班展示；`appointment/index.vue`、`detail-modal.vue` 同步取消申请状态、改约入口与明细字段。
  2. `views/customer/detail-modal.vue` 与 `api/customer.ts` 补全客户画像（消费、积分、券、推荐、归属门店等）。
  3. `views/clinic/form-modal.vue` 经纬度成对校验与营业日选择；门诊列表营业日文案改为区间展示。
  4. `AdminDashboardService`、`ConsumptionAdminService`、`AdminReferralService`、`MembershipAdminService` 等补齐看板与画像所需字段。
- **原因**：四组专项测试中看板信息不足、客户画像字段缺失、门诊表单缺少坐标校验。
- **影响范围**：仅管理端页面展示与查询字段，接口路径不变。

### C 端预约、钱包、资料与推荐页联调

- **改了什么**：
  1. `pages/appointments` 展示取消申请状态（待审批/已通过/已驳回）与改约入口；`pages/appointment` 补充改约摘要、优惠券选择与门店营业状态。
  2. `pages/wallet` 接入尾款支付（余额不足时微信补差）、充值档位与消费记录；`UserConsumptionPaymentService`、`UserRechargeRoutes` 配合调整支付状态流转。
  3. `pages/profile-edit` 支持首次设置归属门店、手机号只读回显；`PointsService`、`UserProfileService` 完善资料积分发放与等级字段。
  4. `pages/referral` 展示邀请记录、档位奖励与月度统计；`pages/coupon` 区分可用/已使用/已过期。
  5. `app.json` 增加 `scope.userLocation` 权限说明与 `requiredPrivateInfos: ["getLocation"]`。
- **原因**：C 端多处页面只有静态结构，缺少与后端新字段的联调；定位能力需要显式声明才能在小程序中使用。
- **影响范围**：小程序上述页面；后端仅补字段与状态，未改动既有接口路径。小程序 `npm run typecheck` 通过。

## 2026-11-19

### 修复多门店隔离与尾款支付的三处缺陷

- **改了什么**：
  1. `admin/service/AdminUserService.kt` 的 `updateUser` 入口统一执行 `requireFullClinicScope`，不再只在改角色/门店授权时才校验。
  2. `user/route/UserConsumptionRoutes.kt` 的错误响应由 `ApiResponse<Any>` 改为 `ApiResponse<Unit>` 并显式设置 HTTP 状态码（无效 ID 400、记录不存在/已支付 404、内部错误 500）。
  3. `admin/service/AdminRoleService.kt` 的 `updateRole` 在 `roleName`/`description` 均为空时跳过 `AdminRoles.update`。
- **原因**：专项测试发现——① 受限门店管理员只要持有 `user:update`，仅传 `displayName`/`email` 就能修改超管等任意管理员的账号资料，与「账号/角色系统管理仅全店范围可写」口径不一致；② `ApiResponse<Any>` 无法生成序列化器，重复支付/无效 ID/记录不存在三类分支统一抛 `SerializationException`，被全局处理包装成 HTTP 400「请求体解析失败」，C 端无法按 404 区分已支付；③ 只改权限的 `PUT /roles/{id}` 会执行空 UPDATE，Exposed 抛 `Can't prepare UPDATE statement without fields to update` 返回 500。
- **影响范围**：受限管理员修改任何管理员账号资料将返回 403（需超管操作）；C 端尾款支付异常分支改回约定的 400/404/500。回归验证：受限账号改他人资料 403，无效 ID/重复支付 404，仅传 `permissionIds` 更新角色 200；`:server:test` 全通过。
- **新增文档**：`doc/管理端-三项专项测试报告.md`，记录多门店权限隔离、消费尾款支付闭环、手机号加密存储三项专项测试的用例、数据库取证、发现的 3 个问题与修复回归结果。

### 新增管理端测试文档

- **改了什么**：新增 `doc/管理端-测试文档.md`，覆盖环境启动与健康检查、测试分层命令（后端编译/测试、前端类型/单测/E2E）、8 个分组 30 个页面清单、10 个 Playwright spec 覆盖矩阵、约 80 条手工用例，以及 11 项已知问题与验证边界。
- **原因**：此前测试资料只有零散的 API 测试报告，管理端缺少统一测试入口与用例基线，回归只能依赖记忆。
- **影响范围**：仅文档，不涉及代码。文档记录 2026-11-19 全量 E2E 结果：94 条用例 93 通过 / 1 失败，失败为 `user-management.spec.ts` 的 Req 7.14 断言范围过宽（把 geekblue 门店 Tag 当作 blue 角色 Tag），页面实现正常，属用例缺陷。

## 2026-11-18

### demo-data.sql 增加母亲节活动与首页轮播

- **改了什么**：`server/demo-data.sql` 新增第 9 节，插入母亲节活动（封面 `/images/mothers-day.jpg`、简介、5 段详情、排序 0、启用、`CURRENT_DATE - 7 天` 至 `+ 1 年`）及绑定该活动的轮播图（`link_type=none`、排序 0、启用）；结果核对增加「活动」「轮播图」两项；头部说明同步改为「本脚本额外补一条母亲节活动」。
- **原因**：活动与轮播图此前只由 `DataSeedService` 在表为空时播种，母亲节那条是手工调用接口录入的，换库或清空演示数据后无法复现。
- **影响范围**：仍保持幂等（按活动标题、`activity_id` 唯一索引去重）。实测连续执行两次，活动/轮播图计数均为 4；事务内删除旧记录后执行可正确插入（活动 12 + 轮播图指向活动 12）并回滚恢复。封面使用小程序包内图片，管理端缩略图会显示裂图，与其余包内图片演示轮播一致。

### 小程序新增母亲节活动演示封面

- **改了什么**：新增 `app/XianTong/miniprogram/images/mothers-day.jpg`（750×422，69KB），作为母亲节活动的演示封面，供 `demo-data.sql` 与包内资源路径 `/images/mothers-day.jpg` 引用。
- **原因**：演示活动封面若指向后台上传文件（`/api/v1/files/...`），换了数据库或环境就 404；与其余演示轮播图一致改用包内图片，任何环境 `git clone` 后即可显示。
- **影响范围**：仅新增一张演示图片，压缩后 69KB，不影响小程序包体积上限。

### 修复管理端图片上传成功却返回 400

- **改了什么**：`admin/route/AdminFileRoutes.kt` 新增 `@Serializable` 的 `UploadedFileDto`（url/fileName/size），上传成功响应由 `call.ok(mapOf(...))` 改为返回该 DTO。
- **原因**：`mapOf("url" to String, "size" to Long)` 被推断为 `Map<String, Any>`，kotlinx.serialization 找不到 `Any` 的序列化器，响应阶段抛 `Serializer for class 'ApiResponse' is not found`，接口返回 400；文件与 `uploaded_file` 记录其实已写入，前端却提示上传失败。所有走该接口的轮播图、门店封面、医生头像上传都受影响。
- **影响范围**：仅响应体类型，字段与 HTTP 200 不变；实测上传 jpg 返回 `{"code":0,"url":"/api/v1/files/...","fileName":"...","size":297171}`，图片可公开访问。

### server 模块忽略运行时上传目录

- **改了什么**：`panel/XianTong/server/.gitignore` 增加 `uploads/`。
- **原因**：图片上传落在 `server/uploads/`，属于运行时数据，不应随代码入库；此前未忽略，每次本地上传都会出现在未跟踪列表，容易误提交。
- **影响范围**：仅本地版本控制，部署环境与接口行为不受影响。

### 小程序底部 tabBar 增加图标

- **改了什么**：`app/XianTong/miniprogram/app.json` 的 `tabBar.list` 四项补充 `iconPath` / `selectedIconPath`；新增 8 张 81×81 透明 PNG（首页、预约、钱包、我的，未选中为灰色 `#999999`、选中为蓝色 `#1890ff`）。
- **原因**：此前底部导航只有文字，缺少图形标识，视觉上与小程序整体风格不统一。
- **影响范围**：仅底部导航展示，页面路由与业务逻辑不变；单张图标 1.1～1.7KB，符合微信 tabBar 图标建议的 81×81、≤40KB 规格。

### 排班管理增加空态提示

- **改了什么**：`views/schedule/index.vue` 使用 vxe-grid 的 `#empty` 插槽自定义空态文案——未选择医生时提示「请先在上方选择医生，再查看或新建排班」，已选择医生但无数据时提示「该医生暂无排班，可点击右上角「新建排班」添加」。
- **原因**：后端 `/schedules` 必须带 `doctorId`（缺失返回 400「缺少医生ID」），页面未选医生时不发请求、表格只显示默认「暂无数据」，用户不知道要先选医生。
- **影响范围**：仅排班页空态展示，查询逻辑与接口不变。

### 修复客户「调整」弹窗的 Modal 命名冲突

- **改了什么**：`views/customer/adjust-modal.vue` 将 `ant-design-vue` 的 `Modal` 以 `AntModal` 别名导入，二次确认改为 `AntModal.confirm`。
- **原因**：文件内同时从 ant-design-vue 导入 `Modal` 又用 `const [Modal, modalApi] = useVbenModal()` 声明同名变量，`vue-tsc` 报 TS2440（导入与本地声明冲突）与 TS2339（`confirm` 不存在），类型检查不通过。
- **影响范围**：仅变量命名，确认弹窗行为与外观不变；`vue-tsc --noEmit` 已通过。

## 2026-11-17

### 轮播图活动下拉的占用标注文案精简

- **改了什么**：`content/banner/form-modal.vue` 中已绑定其他轮播图的活动后缀由「（已绑定其他轮播图）」改为「（已占用）」。
- **原因**：下拉面板宽度约 240px，原后缀被截断为「（已绑定其他轮播…」，语义不完整；置灰已能表达不可选，后缀只需点明原因。
- **影响范围**：仅管理端轮播图表单的选项文案，校验与接口不变。

### 需求文档补充「轮播图关联活动」需求

- **改了什么**：`doc/牙科门诊客户管理小程序_需求文档.docx` 新增 `3.8 首页与活动`（轮播区、轮播与活动一对一、展示规则、活动详情页及异常态）与 `4.12 内容管理（轮播图与活动）`（活动管理、轮播图管理、校验限制、与系统设置的关系）；4.11 中的「首页轮播图」改为指向 4.12；附录 B 页面清单增加「用户端 / 活动详情页」与「管理端 / 内容管理」。
- **原因**：原文档只有 4.11 一句「小程序页面配置（首页轮播图…）」，缺少轮播图与活动的对应关系、展示规则和异常处理，已实现的功能无需求依据。
- **影响范围**：仅需求文档，不影响代码与线上行为。

### 本地演示数据脚本 demo-data.sql + mock 登录固定演示账号

- **改了什么**：新增 `server/demo-data.sql`（单文件、幂等、可重复执行），按小程序 mockData 写入门店 4 家、科室 28 条（每店 7 个）、医生 8 位及门店关联、每周排班（周一至周日 × 上下午，30 分钟一档）、积分商品 5 个、公告 3 条；并以演示用户 `mock_openid_demo` 写入钱包（2500 + 450 赠送）、会员等级、积分汇总 209 分与 13 条积分流水、4 条充值（含 1 条待支付）、6 条钱包流水、14 条预约（4 条 completed 兼作就诊记录）、4 条消费记录、5 张优惠券、8 条站内消息、2 笔积分兑换订单、1 条推荐关系与推荐奖励。`UserAuthService` 未配置微信凭证时 openid 由 `mock_openid_$code` 改为固定 `mock_openid_demo`。
- **原因**：小程序切到真实接口（`USE_MOCK=false`）后各页面无数据可看；而 `wx.login` 的 code 每次都不同，拼进 openid 会导致每次登录都新建用户，演示数据无法挂在登录后的账号上，本地联调也一直在换账号。
- **影响范围**：脚本只针对本地开发库手动执行，生产不跑；公共数据按名称去重、用户维度数据「已有即整批跳过」，重复执行不产生重复行也不覆盖页面上的改动；固定 openid 仅影响未配置微信凭证的环境，多人共用同一后端会共享该演示账号。本地库执行后实测：登录返回 userId=79（openid=mock_openid_demo），积分 209、钱包 2500/450、优惠券 4 张未使用、消息 8 条、就诊记录 4 条、医生号源按已有预约扣减均正常。

### 活动详情页：区分「活动已结束」与「加载失败」并支持重试

- **改了什么**：`utils/request.ts` 在业务错误（`code !== 0`）的 `Error` 上携带 `code` 字段；活动详情页按 `404/400` 展示「活动不存在或已结束」，其余异常展示「活动加载失败」并提供「重新加载」按钮（`onRetryTap` 复用 `loadDetail`）；首页轮播跳转让 `wx.navigateTo` 带 `fail` 提示，并把兜底跳转的注释改为「后端已过滤未绑定活动的轮播，此处仅兜缓存旧数据」。
- **原因**：此前请求层对所有业务错误与网络异常统一 reject，详情页 catch 只关 loading，导致断网、超时、500 全部渲染成「活动不存在或已结束」，用户会误以为活动下线，且没有重试入口；页面栈满时点击轮播也毫无反馈。
- **影响范围**：错误语义改动仅新增 `Error.code` 字段，其他调用方仍是 try-catch，行为不变；活动详情页新增错误态与重试按钮，样式沿用现有空态布局。小程序 `tsc --noEmit` 通过。

## 2026-10-29

### 小程序页面样式打磨 + 演示数据与静态图片补全

- **改了什么**：首页、预约、消息、个人中心四个页面调整卡片内边距与列表样式（`app.scss` 的 `.card` 上下内边距统一、首页新增门店图片位与轮播卡片样式、消息/个人中心配色与间距微调）；`mockData.ts` 补充门店/医生/商品/活动等演示数据；`resolveFileUrl` 支持小程序包内 `/images/...` 原样返回，避免拼后端域名变 404；新增 `images/` 下 18 张本地演示图片与说明。
- **原因**：离线演示时卡片排版偏挤、门店无图，演示数据不足以覆盖预约状态、积分商品、活动等页面；包内图片被误拼上接口域名后加载失败。
- **影响范围**：纯展示层与 mock 数据，`USE_MOCK` 保持 `false`（走真实接口），不影响线上链路；新增图片为演示资源，正式上线可替换为后台上传的图片地址。

### 存量轮播图自动补建活动 + 本地演示数据 + 迁移语法修复

- **改了什么**：`DataSeedService` 增加 `seedBannerActivities()`（对所有 `activity_id` 为空的历史轮播图，按标题/图片补建一条「待完善」活动并回填绑定，幂等）与 `seedDemoContent()`（仅非生产且活动/轮播图都为空时，写入 3 组演示活动 + 已绑定轮播图，图片走小程序包内 `/images/banner-*.jpg`）；修复 `SchemaMigration.addColumnIfMissing` 拼接标识符未加引号导致 `ALTER TABLE user ...` 语法报错、进而中断其后所有迁移的问题（这也是 `mp_banner.activity_id` 之前加不上的原因）。
- **原因**：新模型下未绑定活动的轮播图会在 C 端整体消失，直接上线等于首页轮播清空；本地库 `mp_banner` 为空，无法验证「轮播图 → 活动详情」链路，需要一份可删的演示数据。
- **影响范围**：生产环境升级时会自动生成与原轮播图同名的活动（`created_by=system-backfill`），运营需补详情；演示数据只在开发环境且表为空时写入。实测：本地库已生成 3 活动 + 3 轮播图，`/api/v1/content/home` 返回带 `activityId` 的轮播，`/api/v1/content/activities/{id}` 正常、不存在时返回 404。

### 首页轮播图改为「一张轮播图对应一个活动」

- **改了什么**：新增 `mp_activity` 表与「内容管理 → 活动管理」页面（名称、封面、简介、详情、起止时间、排序、上下线，`AdminContentService` 增加活动 CRUD 与 `ContentAdminRoutes /activities`）；`mp_banner` 增加 `activity_id` 列与唯一索引（`SchemaMigration.migrateMpBannerActivity`，存量行 NULL 可共存）；轮播图新建/编辑必须选择活动，后端校验活动存在且未被其他轮播图占用，`BannerItemDto` 回带 `activityId/activityTitle`；管理端轮播图表单移除「跳转类型/跳转目标」，改为活动下拉（已占用活动置灰）；C 端 `/api/v1/content/home` 只返回「轮播图与活动都启用且在排期内」的项，新增公开接口 `/api/v1/content/activities/{id}`；小程序新增 `pages/activity/activity` 活动详情页（封面、简介、时间、分段详情、立即预约），首页轮播点击改为跳活动详情，仅历史无活动数据才回落旧跳转。
- **原因**：原轮播图只是「图片 + 自由跳转」，运营无法复用活动信息，也无法保证图文一致；需求要求一张轮播图对应一个活动，因此把活动提升为独立可维护实体，轮播图退化为活动的展示位，点击固定进入活动详情。
- **影响范围**：存量未绑定活动的轮播图由启动时的自动补建兜底（见上一条），补建出的活动需运营补充详情；`SaveBannerRequest` 去掉 `linkType/linkTarget`，旧前端提交这两个字段会被忽略（后端固定写 none）；活动停用或过了结束时间会连带隐藏其轮播图；一个活动最多挂一张轮播图（数据库唯一索引兜底）。
- **验证**：后端 `:server:compileKotlin` 通过；管理端 `vue-tsc --noEmit` 通过；小程序 `tsc --noEmit` 通过；已在本地库启动后端实测建表/迁移/接口（见上一条），管理端页面与小程序界面未做人工点测。

### 短信验证码接入腾讯云真实发送 + 凭证外置到本地 .env

- **改了什么**：新增 `common/sms/SmsConfig.kt`（腾讯云短信配置解析，环境变量 > yaml > 空，单一事实源）与 `common/sms/TencentSmsClient.kt`（TC3-HMAC-SHA256 签名直调 SendSms，不引入服务商 SDK，与 `WechatPayClient` 自研签名的做法一致）；`SmsVerificationService.sendVerificationCode` 改为「凭证齐全走真实下发、缺失降级为日志 mock」，并把写验证码挪到发送成功之后（失败不落库）；`StartupPreflight` 增加 `checkSms`（prod 缺失阻断启动、非 prod 告警）；`application.yaml` / `application-prod.yaml` 增加 `sms.tencent` 配置段与变量清单；新增 `server/.env.local.example` 模板与 `server/run-local.sh` 启动脚本，`.env.local` 写入 `server/.gitignore`。
- **原因**：此前短信验证码只把码打到服务端日志（`// TODO: 接入真实 SMS 提供商`），线上用户根本收不到，改手机号流程不可用；微信支付代码本身已完备，只是凭证只能手抄环境变量，容易漏配且密钥易随配置文件入库。统一收敛到 `.env.local` + 环境变量注入后，本地只需填一个文件，生产仍走部署平台环境变量。
- **影响范围**：验证码仍存进程内存（多实例部署换实例校验会失败，需迁 Redis）；`APP_ENV=prod` 且短信凭证不全时服务启动会 fail-fast；本次未拿到真实凭证，`.env.local` 中各项为空占位，相关能力仍走 mock，填值后需重启生效。

### 代码风格：main.kt 改为 import 引入 EngineMain

- **改了什么**：`main.kt` 里的全限定名调用 `io.ktor.server.netty.EngineMain.main(args)` 改为顶部 `import io.ktor.server.netty.EngineMain` 后调用 `EngineMain.main(args)`。
- **原因**：IDE 自动整理导入，消除行内全限定名，行为不变。
- **影响范围**：仅入口文件写法，启动行为与模块加载顺序均无变化。

## 2026-09-22

### 安全修复：PostgreSQL R2DBC 驱动升级（CVE-2025-59432）

- **改了什么**：`gradle/libs.versions.toml` 中 `postgresql` 版本从 `1.0.7.RELEASE` 升级到 `1.1.3.RELEASE`（`org.postgresql:r2dbc-postgresql`）。
- **原因**：Mend.io 扫描发现旧版本传递依赖 `com.ongres.scram:common:2.1`，存在 CVE-2025-59432（CVSS 7.5）时序攻击漏洞——SCRAM 认证中使用 `Arrays.equals` 短路比较密钥/签名，攻击者可通过计时侧通道推断认证凭据。1.1.3.RELEASE 将 scram 依赖升级到 `com.ongres.scram:scram-common:3.2`，改用 `MessageDigest.isEqual` 常量时间比较，彻底修复此漏洞。
- **影响范围**：仅 `libs.versions.toml` 版本号变更，`build.gradle.kts` 无需改动（`libs.postgresql.r2dbc` 引用自动跟随）。R2DBC 驱动 API 向后兼容，无业务代码需调整。

## 2026-09-16

本轮是需求文档差距分析后的**连续三批交付**（2026-09-15 ~ 09-16）：P0 微信登录/支付真实接入、P1（到店扫码签到、积分商城兑换、四个业务定时任务、推荐关系链路修复）、P2 管理端配置完整性（充值档位/会员等级/客户标签/消息模板 CRUD、充值流水分页、代客预约、预约时间轴看板、账号门店数据授权），另含今日收尾的充值档位/会员等级弹窗前端校验。改动跨三端：后端 19 新增 + 约 30 修改，管理端 14 新增 + 10 修改，小程序 8 修改；新增项目级知识库 CODE_WIKI.md，删除根目录遗留的 API.md 与 lefthook.yml。

各批的验证边界见 V 节：微信真实链路与定时任务**未经真机/线上实测**（凭证缺失时全部自动降级 mock），前端 typecheck 与后端编译均通过。

### M. P0：微信小程序登录与微信支付 V3 真实接入

#### M-1. common/wx 三件套与 mock 降级机制

- **改了什么**：新增 `common/wx/WechatConfig.kt`（104 行，配置解析单一事实源）、`WechatMiniClient.kt`（249 行，code2session、getPhoneNumber、access_token 进程内缓存）、`WechatPayClient.kt`（449 行，JSAPI 统一下单、V3 Authorization 签名、平台证书/回调解密验签）。
- **原因**：此前微信登录与支付全部是硬编码 mock，无法上线。三端配置统一走 `WechatConfig`，取值优先级为**环境变量 > application.yaml > 空串**；appId/appSecret 任一缺失则登录回落 `mock_openid`，支付任一项缺失则充值下单直接模拟支付成功——保证无凭证的本地环境仍可全链路联调，缺失时启动日志打 WARN 明示。
- **影响范围**：`WechatMiniClient` 的 access_token 用进程内缓存（带过期时间），单实例部署够用；**多实例部署需迁 Redis**，否则各实例各自刷新会撞微信接口频控。`WechatPayClient` 私钥支持 PEM 文本或 `privateKeyPath` 文件两种注入方式。

#### M-2. 登录链路接真实 code2session / getPhoneNumber

- **改了什么**：`UserAuthService.wechatLogin` 改为「真实调用成功用真实 openid，异常/未配置时回落 mock」；`UserAuthRoutes` 的登录请求体扩展为 `WechatLoginRequest(code, phoneCode?, userInfo?)`，支持把 `wx.getPhoneNumber` 回调的动态令牌换真实手机号，以及 `wx.getUserProfile` 的兜底资料（`WxProfile(nickname, avatarUrl, gender)`）。
- **原因**：真实接口超时或返回 errcode 时若不回落，本地与故障期间所有用户都无法登录；回落只发生在未配置或调用失败时，生产配齐凭证后走的是真实分支。
- **影响范围**：C 端登录端点签名兼容（code 必填，phoneCode/userInfo 可选）。手机号占用仍由 `cuser_uk_phone` 唯一索引兜底。

#### M-3. 充值支付链路与订单状态机

- **改了什么**：`RechargeService.kt`（+约 400 行）重写为订单状态管理：下单（pending）→ 支付回调成功幂等入账（success）→ 失败/退款（failed/refunded），微信回调验签解密后按商户订单号幂等处理，重复通知不会重复加钱。`UserRechargeRoutes` 提供 `POST /api/v1/recharge/create`（JSAPI 下单）、`POST /api/v1/recharge/notify`（微信回调，公网路径）、`GET /api/v1/recharge/{id}/status`（前端轮询）、`GET /api/v1/recharge/tiers`（档位展示）。`SchemaMigration` 新增 `migrateRechargeOrderColumns()` 给 `recharge_record` 补 out_trade_no 等订单列。
- **原因**：支付回调可能重复投递且乱序，入账必须幂等；订单号是对接微信与对账的唯一锚点，不能没有。
- **影响范围**：**`/notify` 必须是公网 HTTPS 地址**（`WECHAT_PAY_NOTIFY_URL`），本地无法接收真实回调，联调走 mock 分支。

#### M-4. 小程序充值页与 API 层

- **改了什么**：`pages/recharge/recharge.ts`（+约 100 行）改为拉取 `/recharge/tiers` 展示配置化档位、调起 `wx.requestPayment`、支付后轮询订单状态；`utils/api.ts` 新增充值段类型与函数（+124 行）；`typings/index.d.ts` 补 4 个字段。
- **原因**：档位此前前端硬编码，与 P2 的档位配置化（见 S-3）必须同源，否则运营改了后台小程序不生效。

### N. 启动预检（fail-fast）与密钥配置外置

- **改了什么**：新增 `Preflight.kt`（Ktor 模块，注册在 modules 列表**第一位**，先于所有业务模块）与 `common/config/StartupPreflight.kt`：启动时一次性校验管理端 JWT、用户端 JWT、签到码 HMAC 密钥、数据库连接、微信小程序/支付、推荐分享域名。`APP_ENV=prod` 时任一密钥缺失/残留开发默认值（`admin-default-secret-change-me` 等）→ 汇总后抛 `IllegalStateException` 阻止启动；非生产只打 WARN。新增 `src/main/resources/application-prod.yaml` 生产配置骨架（所有密钥留空，只走环境变量）。`JwtConfig`（管理端）与 `UserJwtConfig`（用户端）的密钥改为 `GlobalConfig.requireSecret(env, yaml, devDefault)` 解析，顺序为环境变量 `ADMIN_JWT_SECRET`/`USER_JWT_SECRET` > yaml > 开发默认值（仅非 prod）。
- **原因**：配置对象是 lazy 解析的，缺密钥只在首次登录/首次签到才暴露；上线时漏配一个密钥就是线上事故。fail-fast 让错误在部署瞬间暴露，而不是第一个用户触发时。
- **影响范围**：本地开发无任何配置即可启动（全部降级 + WARN）；**生产部署必须准备的环境变量清单**已写进 application-prod.yaml 文件头注释：DB_URL/DB_USERNAME/DB_PASSWORD、ADMIN_JWT_SECRET、USER_JWT_SECRET、CHECKIN_SIGNING_SECRET、WECHAT_APP_ID/SECRET、WECHAT_MCH_ID/API_V3_KEY/MERCHANT_SERIAL、WECHAT_PRIVATE_KEY_PATH、WECHAT_PAY_NOTIFY_URL。生成方式 `openssl rand -hex 32`，两端 JWT 密钥必须各自独立。

### O. P1：到店扫码签到（HMAC 签名码）

#### O-1. CheckinCodeService 安全模型

- **改了什么**：新增 `common/security/CheckinCodeService.kt`：码格式 `dc1.<clinicId>.<HMAC-SHA256签名>`，签名内容为 `dc1.<clinicId>`，base64url 无填充；`issue(clinicId)` 确定性签发（同店同密钥输出一致，可重复打印），`verify(code)` 校验结构/版本/clinicId 合法性并用 `MessageDigest.isEqual` 恒定时间比较防时序侧信道，任一不通过返回 null。密钥取环境变量 `CHECKIN_SIGNING_SECRET` > yaml，缺失时生成一次性随机密钥并 WARN（重启后已打印码全失效，仅本地用）。
- **原因**：此前管理端直接把 `{"clinicId":1}` 明文生成二维码，任何人都能自制任意门店的签到码远程签到。clinicId 在码中明文可见无妨——没有服务端密钥就无法伪造合法签名。设计为**不过期的门店静态码**：码要打印张贴在前台长期使用，过期只会迫使反复重贴；需要整体作废时轮换密钥即可。

#### O-2. 后端签到端点的五重校验

- **改了什么**：`UserAppointmentRoutes` 新增 `POST /api/v1/appointments/{id}/checkin`；`AppointmentService.checkin` 依次校验：① 码能验签解出可信 clinicId；② 门店真实存在；③ 门店处于营业状态；④ 扫码门店与预约门店一致（防在家扫自制码）；⑤ 预约归属本人、状态为 pending/confirmed、且为就诊当天。已签到/已完成/已取消/爽约分别给明确文案。
- **影响范围**：仅新增状态迁移 `pending/confirmed → arrived`，不改既有预约流。

#### O-3. 管理端二维码弹窗

- **改了什么**：新增 `views/clinic/qrcode-modal.vue`：打开时调 `GET /api/admin/clinics/{id}/checkin-code` 从后端取**已签名码原文**，再用浏览器侧 `qrcode.toDataURL` 渲染；门店列表页加「签到码」入口。新增依赖 `qrcode` 与 `@types/qrcode`（package.json + pnpm-lock）。
- **原因**：签名密钥只在服务端，管理端绝不能自行拼码；渲染放浏览器侧是为了后端不引入图片生成依赖。

#### O-4. 小程序扫码上报

- **改了什么**：`pages/appointments` 预约卡片在「pending/confirmed 且就诊日期为今天」时展示「扫码签到」按钮（前端仅做显隐预判，最终以后端校验为准）；点击 `wx.scanCode` 扫码后把码原文**原样上报**，不在小程序侧解析 clinicId；`checkingIn` 锁防重复调起；用户取消扫码不打扰，失败直接展示后端文案。同批次还接入了 `PUT /appointments/{id}/cancel` 取消预约。

### P. P1：积分商城兑换

- **改了什么**：新增 `user/service/PointsMallService.kt`（223 行）与 `user/route/UserPointsMallRoutes.kt`，端点 `GET /api/v1/points/mall/goods`（可兑换商品）、`POST /api/v1/points/mall/exchange`（扣积分 + 生成唯一核销码）、`GET /api/v1/points/mall/orders`（我的兑换记录）。新增 `points_goods`、`points_exchange_order` 两表，DataSeed 播种两个商品：500 积分「口腔检查（单次）」、2000 积分「电动牙刷」。
- **设计约定**：兑换是单向操作（扣积分 + 发核销码），用户到店由前台核销；**管理端核销台未做**，为已知遗留。
- **影响范围**：扣减走 `user_points_summary` 与 `points_records` 流水，余额不足直接报错，不允许为负。

### Q. P1：四个业务定时任务

- **改了什么**：新增 `common/scheduler/` 六个文件：`AppointmentReminderService`（每日 20:05 发次日晚间提醒、10:05 发当日晨间提醒，对应内置模板 appointment_remind_evening/morning）、`AutoNoShowService`（每小时扫描，超时未到诊的 pending/confirmed 自动置 no_show）、`PointsExpireService`（每日，积分过期清零 + 提前 30 天提醒 points_expire_remind）、`MemberLevelReviewService`（年度复评，按消费重算等级），以及 `SchedulerSupport`（守护线程池 + 运行日志）与 `ScheduledNotifier`（优先发微信订阅消息、降级站内信兜底）。新增 `system_job_log` 表做执行记账，任务在 `AdminModule` 启动时装载。
- **幂等设计**：`appointment` 表加「已提醒」标记位（`migrateAppointmentReminderFlags`），重复执行/重启不重复轰炸；年度复评无行级标记，用 `system_job_log` 里带年份的 jobKey（如 `member_level_review_2026`）占位，1 月 1 日当天反复重启也不会连降多级；积分过期列由 `migratePointsRecordExpiryColumns()` 补。
- **影响范围**：微信订阅消息依赖真实模板 ID，未配置时全部降级站内信（见 R 节的公开模板接口）；任务用 daemon 线程池，进程退出不阻塞。**多实例部署时定时任务会多实例重复触发**，当前靠幂等记账兜底，后续应加分布式锁。

### R. P1：推荐关系链路修复与订阅模板公开接口

- **改了什么**：① 小程序 `app.ts`（+77 行）在 onLaunch/onShow 捕获 `query.ref`（分享卡片）与 `scene`（小程序码，需 decodeURIComponent 解析 k=v），暂存 globalData + localStorage（登录前可能多次冷启动），首页登录成功后消费并清空。② 后端 `ReferralService` 修正数据模型：推荐码只存在于**自引用占位行**（referrer_id = referee_id = 本人），绑定推荐关系一律**新增真实关系行**而非 UPDATE 占位行——旧逻辑会抹掉被推荐人自己的推荐码导致其后续无法分享；`SchemaMigration` 新增 `migrateReferralRelationIndex()` 建部分唯一索引 `ref_rel_uk_referee_real ON (referee_id) WHERE referrer_id <> referee_id`，保证一人最多一条真实关系。③ `ContentService`/`UserContentRoutes` 新增公开接口 `GET /api/v1/content/subscribe-templates`：只返回启用且已填真实微信模板 ID 的模板；ID 为空的播种占位不返回，小程序拿不到 ID 就不调 `wx.requestSubscribeMessage`（传空 ID 会直接报错），运营在消息模板配置里填入真实 ID 后无需发版即恢复订阅弹窗。
- **影响范围**：推荐码查询从「按 referrerId 取 limit(1)」改为精确定位自引用行，修复「被推荐后查到的是推荐人的码」的错乱。

### S. P2：管理端配置完整性

#### S-1. 四张配置表 + 迁移 + 菜单权限 seed

- **改了什么**：`AdminTables.kt`（+182 行）新增 7 张表：`recharge_tier`（充值档位）、`customer_tag` + `user_tag_rel`（客户标签与关联）、`admin_user_clinic`（账号-门店授权，见 S-5）、`points_goods`/`points_exchange_order`（积分商城，见 P 节）、`system_job_log`（定时任务记账）；消息模板表 `message_template` 同批启用。`DataSeedService.kt`（+183 行）播种三条内置消息模板（appointment_remind_evening/morning、points_expire_remind，**禁删且 templateKey 锁定**）、两个积分商品，以及菜单：充值档位（/member/tier）、会员等级（/member/level）、充值流水（/recharge/records）、客户标签（/customer/tags）、消息模板（/notification/template）、预约看板（/appointment/board），并补齐对应权限码（recharge_tier:list、member_level:list、recharge:list、customer_tag:list、message_template:list、appointment:create、clinic:data:all 等）。
- **影响范围**：幂等机制沿用 ensureMenu/权限判重，已部署库重启即生效；新菜单只关联 super_admin，其他角色需在角色管理勾选。新页面路由由 DB 菜单 seed 的 component 路径经 import.meta.glob 自动映射。

#### S-2. ClinicScope 门店数据隔离

- **改了什么**：新增 `admin/auth/ClinicScope.kt`：从当前账号解析 `ClinicScope(all, clinicIds)`——拥有 `clinic:data:all` 权限或 super_admin 为全店；否则取 `admin_user_clinic_rel` 的授权列表；无授权为空范围。看板（DashboardRoutes/AdminDashboardService：预约/营收按业务行 clinicId、客户类指标按 primaryClinicId 过滤，空范围直接返回零值）、预约、客户、消费、充值流水等查询服务全部收窄为接受 scope；`VbenRoutes` 的 userInfo 下发 `clinicIds` 与全店标记供前端控制。
- **原因**：多门店账号此前能看到全部门店数据，属越权；隔离必须在后端查询层做，前端隐藏入口不算数。
- **影响范围**：**存量非 super_admin 账号需在用户管理页手工授权门店**，否则看不到任何业务数据（拥有 clinic:data:all 的角色豁免）。

#### S-3. 配置化 CRUD（档位/等级/标签/模板 + 流水分页 + 客户打标）

- **改了什么**：新增 `admin/service/MembershipAdminService.kt`、`admin/route/MembershipAdminRoutes.kt` 与 `dto/request/ManageRequests.kt`、`dto/response/ManageResponse.kt`，端点：`/recharge-tiers` GET/POST/PUT/DELETE、`/member-levels` GET/POST/PUT/DELETE（**有关联客户的等级删除返回 409**）、`/recharge-records` 分页 GET（keyword/clinicId/status/dateFrom/dateTo）、`/customer-tags` CRUD + `/customer-tags/users/{userId}` GET/PUT（客户打标）、`/message-templates` GET/POST/PUT/DELETE（内置模板禁删）。档位逻辑下沉 `common/RechargeTierService.kt` 供 C 端 /recharge/tiers 与管理端共享同一事实源。
- **管理端页面**：新增 API 文件 `api/{recharge,member,customerTag,messageTemplate}.ts`；页面 `views/member/{tier,level}.vue + 两个 modal`、`views/recharge/records.vue`、`views/customer/tags.vue + tag-modal.vue`、`views/notification/template/{index,form-modal}.vue`；客户列表接入标签列与筛选，客户详情弹窗内可管理标签。

#### S-4. 代客预约 + 日期范围筛选 + 时间轴看板

- **改了什么**：`BusinessServices.kt` 新增 `AppointmentAdminService.createAppointment`：校验日期格式、ClinicScope 门店范围、客户/医生状态、排班匹配、容量冲突；代客预约**默认 confirmed、跳过爽约黑名单检查**（前台替客户操作不应被黑名单拦截）。`GET /api/admin/appointments` 增加 `dateFrom/dateTo`（yyyy-MM-dd）筛选。新增 `views/appointment/board.vue`（时间轴看板：单日单店一次查询、前端按医生/时段分组，可切天切店）与 `create-modal.vue`（代约弹窗）；预约列表页加日期范围筛选；`api/appointment.ts` 同步。
- **实现注意**：Exposed r2dbc insert 块内列赋值必须用表名限定（`it[Appointments.userId]`），裸列名在多列同名场景编译报歧义。

#### S-5. 账号门店多选授权

- **改了什么**：`views/system/user/form-modal.vue` 增加「授权门店」多选（ApiSelect 绑定 getClinics，空选 = 无任何门店数据，help 文案说明 clinic:data:all 豁免）；新建/编辑均提交 clinicIds，编辑时全量覆盖（含清空）；`UserRequests`/`UserResponses` 增加 clinicIds 字段；用户列表展示授权情况。

### T. 充值档位 / 会员等级弹窗前端校验（今日收尾）

- **改了什么**：`views/member/tier-modal.vue` 与 `level-modal.vue` 在 Vben 表单只有 required/selectRequired 两条内置规则的限制下，采用两层校验：① `componentProps` 实时约束（maxLength+showCount、InputNumber 的 min/max/precision）；② 弹窗打开时拉取全量档位/等级缓存，`onConfirm` 中做类型转换与业务校验——档位：名称 1-30 字、门槛 (0, 999999]、赠送比例 0~1、排序 0-9999 整数、**门槛金额唯一**（以「分」四舍五入取整比较规避浮点误差，比对排除当前编辑项）；等级：编码 1-9999 整数且唯一、名称 1-20 字、升级门槛 0-9999999、折扣 0.01~1、权益说明 ≤500 字。文本提交前 trim，校验失败 `message.error` 并中断。
- **原因与边界**：唯一性是后端也兜的约束，前端先拦可以少一次请求；拉取列表失败时静默降级为空数组（不阻塞操作，最终以后端校验为准）。

### U. 文档与仓库清理

- **新增 CODE_WIKI.md**（1684 行）：项目级代码知识库，覆盖整体架构、Ktor 模块布局/路由清单/实体表/鉴权、Vben monorepo 结构、小程序页面清单与运行方式，最后更新 2026-09-15。
- **删除根目录 API.md 与 lefthook.yml**：前者为服务端初始化期的接口文档，已被 CODE_WIKI.md 与各路由实现取代；仓库实际未启用 lefthook 钩子，配置文件为死配置。
- **.gitignore 增加 `.trae/`**：IDE/代理的本地工作目录（含实施计划等过程文档），不入库。

### V. 验证结果与验证边界

| 验证项 | 命令 | 结果 |
| --- | --- | --- |
| 后端编译 | `./gradlew :server:compileKotlin -q --console=plain` | 零输出（成功） |
| 管理端类型 | `pnpm -F @vben/web-antd run typecheck` | EXIT=0 |
| 小程序类型 | `npx tsc --noEmit -p tsconfig.json` | 前序批次已验证通过 |

验证边界（上线前必须补的实测）：

1. **微信真实链路未实测**：微信支付 `/notify` 回调需公网 HTTPS，本地无法接收；配齐凭证后必须做真机登录、真机支付、回调验签、退款对账测试。
2. **定时任务未实跑**：四个任务只做了编译验证与幂等设计，触发时刻（20:05/10:05/整点/每日/1/1）未真实等待验证；多实例部署需补分布式锁。
3. **e2e 未回归**：本轮未跑 Playwright，管理端新页面（看板/档位/等级/标签/模板/流水）与小程序签到/兑换仅有类型检查与编译保证。
4. IDE Kotlin 插件（2.1.0）与 stdlib 2.4.0 / Exposed 1.3.1 元数据不匹配，GetDiagnostics 的 Unresolved reference 全为噪音，后端只认 gradle 编译结果。

上线检查清单：① 配齐 application-prod.yaml 文件头所列全部环境变量；② 微信公众平台配置 request/uploadFile 合法域名与支付回调 HTTPS；③ 配置稳定的 CHECKIN_SIGNING_SECRET 后打印各门店签到码；④ 给非 super_admin 角色授权门店；⑤ 录入真实微信订阅消息模板 ID；⑥ 数据库迁移全部幂等（补列/索引/建表），重启自动执行。

## 2026-09-14

本轮实施需求文档差距分析的**第 1 步**：补齐「小程序个人中心」与「首页内容配置」两条链路，并先清掉四个会在实施过程中直接绊住人的前置阻塞点（B1~B4，见 H 节）。改动跨三端：后端 6 新增 + 8 修改 + 1 迁移，管理端 6 新增 + 1 修改，小程序 16 新增 + 14 修改。

按用户指示「第 1 步不验证」，**跳过正式验证门**——`pnpm exec playwright test`（e2e）与 `pnpm run test:unit` 未跑，content 模块也没有新增 e2e 规格；只跑了编译/类型/风格层面的轻量验证，结果与验证边界见 L 节。

### H. 四个前置阻塞点

#### H-1. 首页图片全是死链（B1）

- **改了什么**：`miniprogram/images/` 目录下只有一个 README.md，而首页 `data` 里硬编码的 3 条 banners（`/images/banner{1,2,3}.jpg`）与 4 条 quickActions（`/images/icon-*.png`）全部指向不存在的文件。本轮 banners 改为后端下发（见 I-3、K-4），quickActions 的 `icon` 字段改为 emoji（📅💰🎁👥），`.quick-action-icon` 字号从 24rpx 提到 44rpx。
- **原因**：死链在真机上表现为轮播区一片空白加四个快捷入口没有图标，是首页最显眼的破相；而补图需要真实设计素材，不是代码层面能解决的问题。emoji 按字号渲染，沿用 24rpx 会小到看不清。
- **影响范围**：仅首页。emoji 方案不引入任何资源文件，也就不存在再次死链的可能。收尾用 `grep -rn "/images/" pages/ utils/ app.ts app.json` 复查为空，全库无残留引用。

#### H-2. 改手机号撞唯一索引返回 500（B2）

- **改了什么**：`user/route/UserApiErrors.kt`（53→96 行）的 `translateApiError` 从两分支扩成三分支，新增 SQLState 23505 识别，命中回 409 并给出用户能据以修正的文案。
- **取证细节**：映射表的键取自 `AdminTables` 里 uniqueIndex 的名字（`cuser_uk_phone` → 「该手机号已被其他账号使用」、`cuser_uk_openid` → 「该微信账号已绑定其他用户」），因为 PostgreSQL 的报错原文形如 `duplicate key value violates unique constraint "cuser_uk_phone"`，约束名稳定且不随数据变化，比解析列名可靠。查找方式是 `generateSequence<Throwable>(e) { it.cause }.filterIsInstance<R2dbcException>().firstOrNull { it.sqlState == "23505" }`——必须沿 cause 链遍历，Exposed 的事务层与 R2DBC 驱动都可能把原始异常裹进别的异常再抛。未命中映射表时回通用文案「数据重复，请检查后重试」，不暴露是哪个约束。
- **原因**：改手机号撞上他人已用号码是业务常态而非故障。回 500 会让用户以为系统坏了并反复重试，而重试永远不会让重复的号码变得不重复。
- **影响范围**：所有走 `translateApiError` 的 C 端路由。冲突分支记 WARN 而非 ERROR，避免淹没真正的服务器故障形成告警噪音（与既有的请求体解析分支同理）。三个分支都不回传 `e.message`：底层异常的文本会把表名/列名/约束名乃至服务器绝对路径暴露给 C 端用户。

#### H-3. 管理端零上传能力（B3）

- **改了什么**：新增 `admin/route/AdminFileRoutes.kt`（103 行），提供 `POST /api/admin/files/upload` 与 `DELETE /api/admin/files/{fileName}`，两个端点均要求 `content:manage` 权限；在 `AdminModule.adminRouting()` 的 `/api/admin` route 下挂载。管理端配套新增 `api/upload.ts`（30 行）。
- **原因**：既有的 `POST /api/v1/files/upload` 位于 `userAuthenticated { }` 内，管理员 JWT 进不去。没有上传能力，轮播图配置页就只能让管理员手填外链，而外链图在小程序里还要额外配 downloadFile 合法域名。
- **取证细节**：前端用 `requestClient.upload(url, { file })` 走 FileUploader，FormData 的 Content-Type 由 axios 在浏览器环境自动设置（带 boundary），不能手写。默认 10s 超时对 5MB 图片偏紧，弱网下容易在传完前被中断，显式设为 60s。后端把 multipart 读取与业务校验拆成两段 try：前者失败包 500 且不回传 `e.message`，后者抛 ValidationException 冒泡到 StatusPages 映射 400。
- **影响范围**：管理端新增两个端点。**素材的读取端点仍在 C 端命名空间**（`GET /api/v1/files/{fileName}`，公开），因此管理端上传后拿到的相对地址在 dev 下需要额外的 vite 代理，见 J-2。

#### H-4. FileUploadService 下沉到 common 避免包循环（B4）

- **改了什么**：`user/service/FileUploadService.kt` 移到 `common/FileUploadService.kt`（git 识别为 rename），`user/UserModule.kt`、`user/route/FileUploadRoutes.kt`、`admin/AdminModule.kt` 三处 import 改指 `com.dentalclinic.common.FileUploadService`。
- **原因**：H-3 让管理端也要上传，但 user 包已依赖 admin 包（54 处），admin 反向 import `user.service` 会形成包循环。与 `BaseService`、`ReferralRewardService` 下沉 common 的理由一致。
- **影响范围**：`saveFile`/`deleteFile`/`batchDeleteFiles` 三个方法新增 `ownerType` 参数（默认 `OWNER_USER`，签名向后兼容）；companion object 加 `OWNER_USER`/`OWNER_ADMIN`/`ADMIN_OWNER_ID` 三个常量。删除时的归属校验**同时比对 userId 与 ownerType**：管理端文件的 userId 统一写 0，只比 userId 会让任意两个管理员互相删掉对方上传的文件，也会让 id 恰为 0 的 C 端用户碰到管理端文件。`getFilePath` 的路径越界防护（空字节拦截 + canonicalFile + 带分隔符前缀比较）随迁移保留未动。

#### H-5. 收尾时清掉的两处残留

- **改了什么**：其一，`user/service/FileUploadService.kt` 在迁移后仍留在磁盘上（9616 字节，内容与 common 版仅差 package 行、一行 import 与一段说明注释），处于 git 未跟踪状态且无任何代码引用，已删除。其二，`server/build.gradle.kts` 有一处只删掉一个空行的改动，与本轮无关，已 `git checkout --` 还原。
- **原因**：两个同名类分居 `com.dentalclinic.user.service` 与 `com.dentalclinic.common` 两个包，编译不报错（FQN 不冲突，所有 import 都已指向 common 版），因此不会被任何一道验证门发现，但它是死代码：后来人改上传逻辑时很可能改到不生效的那一份。
- **影响范围**：删除后重跑 `./gradlew :server:cleanCompileKotlin :server:test`，BUILD SUCCESSFUL——L 节的后端两道门是删完之后跑的，不是复用删之前的结果。

### I. 后端：小程序内容配置与 C 端资料接口

#### I-1. mp_banner / mp_notice 两表与 uploaded_file.owner_type

- **改了什么**：`admin/entity/AdminTables.kt`（+81 行）新增 `MpBanners`（表 `mp_banner`）、`MpNotices`（表 `mp_notice`）与常量对象 `ContentLinkType`（`none`/`page`/`webview`，另有 `ALL` 集合供校验用）；`UploadedFiles` 加 `owner_type varchar(10) default 'user'`。`common/config/SchemaMigration.kt` 新增 `migrateUploadedFileOwnerType()` 并接入 `migrate()` 调用链。
- **表结构**：banner 为 title(100) / image_url(500) / link_type(20) / link_target(500, nullable) / sort_order / status / start_at / end_at / created_by / created_at / updated_at，另建索引 `mp_banner_idx_status_sort (status, sort_order)`；notice 同构，用一个 content 列替换 title + image_url。
- **原因**：不复用既有的 `admin_system_config`——它的 `config_value` 只有 varchar(500)，且管理端是单行 key-value 编辑器，装不下多条「图片 + 标题 + 跳转 + 排期」记录。owner_type 必须走显式迁移，因为 `SchemaUtils.create()` 只建缺失的表、不给已有表补列。
- **影响范围**：历史 `uploaded_file` 行全是 C 端上传，`DEFAULT 'user'` 即正确语义，无需回填。迁移幂等（`addColumnIfMissing`），已部署库重启一次即可。

#### I-2. 管理端 CRUD

- **改了什么**：新增 `admin/service/AdminContentService.kt`（286 行）与 `admin/route/ContentAdminRoutes.kt`（109 行）。`/api/admin/banners` 与 `/api/admin/notices` 各提供 GET 列表（支持 `?status=` 过滤）/ POST / PUT `{id}` / DELETE `{id}`；读操作要 `content:view`，写操作要 `content:manage`。DTO 为 `SaveBannerRequest`、`SaveNoticeRequest`、`BannerItemDto`、`NoticeItemDto`。
- **原因**：管理端列表看全量（含已下线与未到期的），排期过滤只发生在 C 端接口，否则运营没法提前录入待上线的素材。
- **影响范围**：校验集中在 `validateBanner`/`validateNotice`/`validateCommon`：linkType 必须在 `ContentLinkType.ALL` 内；非 none 必须有 linkTarget；webview 的 linkTarget 必须是 https；endAt 不早于 startAt。`parseDate(value, endOfDay)` 与 `AdminCouponService` 同口径——起始补 00:00:00、截止补 23:59:59，同时容忍 `yyyy-MM-dd HH:mm:ss` 全格式，避免运营从 Excel 粘时间进来就报格式错误。

#### I-3. C 端公开接口 GET /api/v1/content/home

- **改了什么**：新增 `user/service/ContentService.kt`（101 行）与 `user/route/UserContentRoutes.kt`（41 行），一次返回 `{ banners, notices }`；DTO 为 `BannerDto(id, title, imageUrl, linkType, linkTarget)`、`NoticeDto(id, content, linkType, linkTarget)`、`HomeContentDto`。路由挂在 `userAuthenticated` **之外**。
- **原因**：合成一个接口而不是 banner、notice 各一个，是为了少一轮 RTT——需求 5.1 要求首屏 <2s。放在鉴权外是因为首页在未登录状态也要展示轮播图与公告。
- **影响范围**：排期三条件为 `status = 1` 且 `(start_at is null 或 <= now)` 且 `(end_at is null 或 >= now)`，命中 I-1 建的复合索引；返回条数上限 `MAX_BANNERS = 10`、`MAX_NOTICES = 5`。异常走 `translateApiError`，与其他 C 端路由一致。

#### I-4. /profile/me 返回真实会员等级与累计消费

- **改了什么**：新增 `user/service/UserProfileService.kt`（198 行），`user/route/UserProfileRoutes.kt` 从 159 行的内联查询瘦身为 84 行的纯路由（查库与校验逻辑全部搬进 service）。`UserProfileDto` 新增 levelCode / levelName / discountRate / benefits / accumulatedConsumption / nextLevelCost 六个字段。
- **原因**：需求 3.7.1 的等级卡片此前在小程序侧是硬编码的「Lv1 / 普通会员 / 距升级 3000」，接口不下发这些字段，前端就只能造假。
- **实现细节**：`getProfile(userId)` 一次取全 `MemberLevels`（该表只有 4 行）在内存里算当前级与下一级，避免两次查询；用户关联的等级记录缺失时兜底到最低级而不是返回 null；已是最高级时 `nextLevelCost = null`（因此小程序侧该字段类型是 `number | null`）。`parseBenefits(raw)` 处理的是 `member_level.benefits` 这个 **text 列存 `{"benefits":[...]}` JSON 文本**的情况（不是 exposed-json 列），解析失败降级为空列表而不抛异常。
- **影响范围**：`updateProfile` 只做格式校验（手机号 `^1[3-9]\d{9}$`、gender ∈ {1,2}、age ∈ 0..150、姓名/昵称非空白），返回 sealed class `ProfileUpdateResult`（Success / NotFound / Error）。唯一约束冲突**不在 service 里捕获**，交路由层的 `translateApiError` 翻译成 409（见 H-2）——在 service 里 catch 会把它变成一条正常的返回值，丢掉 H-2 刚建立的语义。手机号只做格式校验、不做验证码校验，因为短信通道与真实微信 code2Session 尚未接入，号码占用由 `cuser_uk_phone` 唯一索引兜底。

#### I-5. 权限与菜单 seed

- **改了什么**：`admin/service/DataSeedService.kt`（+20/-1）新增权限 `content:view`（查看小程序内容）与 `content:manage`（管理小程序内容）；新增一级目录「内容管理」（routePath `/content`，icon `lucide:image`，sortOrder 75）与两个子菜单「轮播图管理」（`/content/banner` → `/content/banner/index`，icon `lucide:images`）、「公告管理」（`/content/notice` → `/content/notice/index`，icon `lucide:megaphone`）；`linkMenusToSuperAdmin` 的 menuPaths 补 `/content`、`/content/banner`、`/content/notice` 三条；seed 完成的日志文案同步加上 content。
- **原因**：项目是 `accessMode: 'backend'`，菜单全部由 `/menu/all` 下发，不 seed 就看不到入口。
- **影响范围**：幂等性沿用既有机制——`ensureMenu` 按 routePath 判重、权限按 permissionCode 判重、super_admin 每次启动补齐全部权限与菜单，因此已部署的库重启一次即可看到新菜单，不需要手工插数据。**有意不 seed 默认轮播图/公告**：没有真实图片素材，seed 假 URL 等于把 H-1 刚清掉的死链又装回去；小程序侧对空列表有 `wx:if` 兜底（整块不渲染），管理员录入后即生效。

### J. 管理端：内容管理两个配置页

#### J-1. api/content.ts 与 banner / notice 两个页面

- **改了什么**：新增 `api/content.ts`（72 行，`ContentLinkType` 联合类型 + `BannerItem`/`NoticeItem` 接口 + 8 个 CRUD 函数）与 `views/content/{banner,notice}/{index,form-modal}.vue`（4 文件共 631 行，其中 banner/form-modal 226 行、notice/form-modal 145 行）。
- **图片地址独立于 schema 管理**：banner 表单的 `imageUrl` 用 `ref<string>('')` 单独持有，配 antd `Upload` 的 `customRequest` 直传，`onConfirm` 时先校验 imageUrl 非空再 `formApi.validate()`，payload 手动合并。原因是 adapter 里的 Upload 组件绑的是 fileList 数组，而后端存的是单个 URL 字符串，两套模型对不上，硬塞进 schema 要在 onChange 里反复拆装。
- **linkTarget 用 schema 的 `dependencies`**：`if: values => values.linkType !== 'none'`（隐藏）、`rules: values => values.linkType === 'none' ? null : 'required'`（动态必填）、`triggerFields: ['linkType']`。同时保留一个手填 URL 的 Input，便于运营直接粘已有素材地址。
- **两个交互细节**：前端做 5MB 前置拦截（后端也拦，但等传完再报错体验差）；上传失败时只在 `!error?.response` 的情况下弹 toast，因为 requestClient 的响应拦截器已经弹过一次，不判就会双重提示。
- **图标选型**：用 `@vben/icons` 的 `IconifyIcon`，不用 `@ant-design/icons-vue`——后者不在 web-antd 的 dependencies 里（首次写完才发现）。loading 态用 `class="animate-spin"`，因为 @iconify/vue 的 Icon 没有 `spin` 属性。

#### J-2. vite dev server 补 /api/v1 代理

- **改了什么**：`apps/web-antd/vite.config.ts` 新增 `/api/v1` → `http://localhost:8080` 的代理。
- **原因**：上传素材的读取端点在 C 端命名空间下（`GET /api/v1/files/{fileName}`），而 `requestClient` 的 baseURL 是 `/api/admin`，原有代理只覆盖 `/api/admin`。不代理的话，管理端上传成功后拿到的相对地址在 dev 下 404，轮播图预览、门店封面、医生头像全是裂图。
- **影响范围**：仅 dev server；生产由 Nginx 统一转发，不受影响。

### K. 小程序：个人中心四页与首页改造

#### K-1. 四个新页面（16 文件 878 行）

- **改了什么**：新增 `pages/profile-edit`（4 文件 268 行，编辑姓名/昵称/手机号/性别/年龄，头像走 `wx.chooseMedia` + `uploadFile`）、`pages/medical-records`（4 文件 163 行，就诊记录列表，分页 + 关键词搜索）、`pages/medical-record-detail`（4 文件 192 行，单次就诊详情含消费明细）、`pages/messages`（4 文件 255 行，消息中心，读/未读与标记已读）；`app.json` 注册四页。
- **原因**：需求 3.7 个人中心里的这三项（编辑资料、就诊记录、消息中心）此前是 `wx.showToast({ title: 'xx开发中' })` 占位，点了只弹 toast。对应后端接口（`PUT /profile/me`、`GET /medical-records`、`GET /messages`）早就存在，缺的只是页面。
- **一处逻辑修正**：`medical-record-detail` 最初写了个 `onCallClinic`，把 `record.clinicAddress` 当电话号码传给 `wx.makePhoneCall`——详情 DTO 里根本没有门诊电话字段，地址字符串喂给拨号是错的。已删掉该方法与对应按钮，只保留「再次预约」。
- **profile-edit 的错误呈现**：提交失败时直接展示 `error.message`，这样 H-2 的 409 文案（「该手机号已被其他账号使用」）能原样呈现给用户，而不是被吞成一句「保存失败」。

#### K-2. api.ts 与 types/index.ts 补齐

- **改了什么**：`utils/api.ts` 442→552 行——`UserProfileResponse` 扩展 6 个会员字段；新增「就诊记录」段（`MedicalRecord`/`ConsumptionDetail`/`MedicalRecordDetail`/`MedicalRecordsResponse` + `getMedicalRecords(page, pageSize, keyword?)` + `getMedicalRecordDetail(id)`）与「首页内容」段（`ContentLinkType`/`Banner`/`Notice`/`HomeContent` + `getHomeContent()`，`needAuth = false`）；`updateUserProfile` 的返回类型改为 `put<null>`。`types/index.ts` 167→226 行——`UserInfo` 加 balance/bonusBalance/nickname，`MemberLevel.nextLevelCost` 改 `number | null`，新增 `MedicalRecord`/`ConsumptionDetail`/`MedicalRecordDetail`/`ContentLinkType`/`Banner`/`Notice`。
- **原因**：`updateUserProfile` 原声明的返回类型带着 data，而后端 `PUT /profile/me` 只回 code/message；`nextLevelCost` 改成可空是因为已是最高等级时后端回 null（见 I-4），保持 `number` 会让前端把 null 当 0 算进度条。
- **影响范围**：仅类型与新增函数，未改动既有函数签名，现有页面无需跟改。

#### K-3. 相对文件地址的解析

- **改了什么**：`utils/request.ts` 拆出并导出 `API_ORIGIN`，`BASE_URL` 改为 `${API_ORIGIN}/api/v1` 模板串；`utils/util.ts` 新增 `resolveFileUrl(url)`。
- **原因**：后端返回的文件地址是相对路径（`FileUploadService` 的 `baseUrl` 为 `/api/v1/files`），而小程序的 `<image src>` 不认相对路径，直接绑上去就是裂图。
- **影响范围**：`resolveFileUrl` 对 `//`、`data:`、`wxfile://`、`http://tmp/`、`^https?://` 五种前缀原样返回（`wx.chooseMedia` 的临时路径与网络图都落在这几类），其余拼 `API_ORIGIN`。导出 `API_ORIGIN` 而不是让 util 再写一遍域名，避免两处配置漂移。

#### K-4. 首页轮播图与公告改后端下发

- **改了什么**：`pages/index/index.ts`（309→402 行）——`data.banners`/`data.notices` 改为空数组，新增 `loadHomeContent()` 在 `onShow` 里当两者都为空时补拉；`navigateByContent(linkType, linkTarget)` 统一处理跳转；新增 `onBannerImageError(e)`。`index.wxml` 用 `<image>` + `wx:if` 渲染轮播、公告改纵向 swiper；`index.scss` 新增 `.banner-item { position: relative }`、`.banner-image`、`.notice-bar`/`.notice-icon`/`.notice-swiper`/`.notice-item`。
- **跳转策略**：`none` 或无 target 直接返回；`webview` 明确 toast「该活动暂不支持在小程序内打开」而不是静默失败；`page` 类型先查 `TAB_BAR_PAGES` 决定用 `switchTab` 还是 `navigateTo`，`navigateTo` 带 fail 回调提示「页面不存在」。
- **原因**：webview 之所以只提示不跳转，是因为项目里没有 web-view 承载页。后端 `AdminContentService.validateCommon` 仍允许录入 https 的 webview 目标——管理端能力保持完整，C 端待补承载页，这样补的时候不用改数据也不用改管理端。
- **影响范围**：`onBannerImageError` 在图片加载失败时把该项的 image 置空（``this.setData({ [`banners[${index}].image`]: '' })``），配合 wxml 的 wx:if 让整项退化为纯色标题块，而不是留一个灰色破图占位。余额行改为读 `userInfo.balance`/`bonusBalance` 真值，此前是硬编码的假数字。

#### K-5. 顺带修掉一个既有的静默失败

- **改了什么**：`index.ts` 新增 `TAB_BAR_PAGES` 常量（四个 tab 路径），`onQuickAction` 与 `onClinicTap` 由 `wx.navigateTo` 改为按该常量选 `switchTab`；`app.ts` 与 `typings/index.d.ts` 新增 `globalData.pendingClinicId` 字段与 `setPendingClinicId(id)` 方法；`pages/appointment/appointment.ts` 新增 `onShow()`，读取 `pendingClinicId` 后**立即置空**再 setData + `loadDepartments()`。
- **原因**：首页 quickActions 的「预约挂号」（`/pages/appointment/appointment`）与门店卡片点击都在用 `navigateTo` 跳 tabBar 页面，而 `navigateTo` 不能跳 tabBar、会**静默失败**——点了完全没反应，控制台也不报错。这是本轮之前就存在的缺陷，改首页时顺手撞到。
- **影响范围**：门店 id 因为 `switchTab` 不支持带 query，改走 `globalData.pendingClinicId` 中转。`onShow` 里读完立刻置空是必要的：否则用户自己切到预约 tab 时会被上一次点击残留的门店 id 悄悄改掉选择。

#### K-6. profile 页对齐真实数据

- **改了什么**：`pages/profile/profile.ts`（141→171 行）——`loadUserInfo` 用后端真实字段填 `memberLevel`（levelCode/levelName/discountRate/benefits/nextLevelCost）与 `totalSpent`（accumulatedConsumption）、balance、bonusBalance、avatar（经 `resolveFileUrl`），不再硬编码 Lv1/普通会员/3000；`onLoad` 只做 `checkLogin()`，实际取数移到 `onShow`；新增 `formatDiscount(discount)`；`editProfile`/`goToVisitRecords`/`goToMessages` 三个 toast 占位改为 `wx.navigateTo`。`profile.wxml` 加余额行、权益标签、折扣行；`profile.scss` +24 行。
- **原因**：取数移到 `onShow` 是为了从 profile-edit 返回时资料能自动刷新（`onLoad` 在页面栈里只跑一次）。
- **两处显示细节**：折扣不在 wxml 里直接写 `discount * 10`，因为会出浮点尾差（0.57 × 10 = 5.699999999999999），改在 ts 侧用 `Number((discount * 10).toFixed(2))`，且 `discount >= 1` 时返回空串让 wxml 隐藏该行。升级进度条的显示条件从 `nextLevelCost > 0 && userInfo.totalSpent` 改为只判 `nextLevelCost > 0` 并加 `wx:else` 分支显示「已是当前最高等级」——原条件下累计消费为 0 的新用户看不到进度条，而新用户恰恰是最该看到升级激励的一批。

### L. 验证结果与验证边界

| 验证项 | 命令 | 结果 |
| --- | --- | --- |
| 后端编译 | `./gradlew :server:cleanCompileKotlin` | BUILD SUCCESSFUL（强制重编、非 UP-TO-DATE），日志无 `w:` 告警 |
| 后端测试 | `./gradlew :server:test` | BUILD SUCCESSFUL in 43s（`compileTestKotlin` 与 `test` 均真实执行） |
| 后端打包 | `./gradlew :server:build -x test` | EXIT=0 |
| 管理端类型 | `pnpm typecheck` | EXIT=0（初次报 4 处 TS2345，见下） |
| 管理端风格 | `npx oxlint --config oxlint.config.ts` | Found 0 warnings and 0 errors（6 文件 / 217 规则） |
| 管理端格式 | `npx oxfmt` + `npx eslint` | 均无输出 |
| 小程序类型 | `npx tsc --noEmit -p tsconfig.json` | EXIT=0 |
| 死链复查 | `grep -rn "/images/" pages/ utils/ app.ts app.json` | 空 |

四点说明。

其一，typecheck 初次报 4 处 TS2345：`views/content/{banner,notice}/index.vue` 的 `onEdit(row: BannerItem)` / `onDelete(row: BannerItem)` 与 vxe grid slot 传进来的 `Record<string, any>` 不兼容。按项目既有约定（`views/clinic/index.vue` 用的就是 `row: any`）移除 `import type` 并把参数改成 `any`。这是 vxe slot 类型定义的既有限制，不是本轮引入的问题。

其二，小程序的 `npx tsc --noEmit` 首次执行无任何输出，为确认它不是空跑，先用 `--listFiles | grep -c miniprogram` 得到 20 个文件，再写入一个 `const x: number = "abc"` 的探针文件确认能报 TS2322，随后删除探针。

其三，后端两道门是在删掉 H-5 那个死代码副本之后重跑的，不是复用删之前的结果。

其四，`grep -rn` 在 zsh 下不能直接写 `--include=*.ts`（会报 `no matches found`），改用显式目录列表。

**验证边界**：按用户指示跳过了 e2e 与单元测试，因此新增的两个管理端配置页与四个小程序页面**未经浏览器/真机实测**，其正确性只有类型检查、lint 与后端编译/测试保证。内容配置的完整链路（管理端上传图 → 存 mp_banner → 小程序首页拉取渲染）需要在后端起来之后手工走一遍。

**运维提示**：

- 数据库无需手工迁移：`mp_banner`/`mp_notice` 由 `SchemaUtils.create` 建表，`uploaded_file.owner_type` 由 `SchemaMigration` 补列，两者都在启动时幂等执行。
- 新菜单只自动关联了 super_admin。其他角色要看到「内容管理」，需在「系统管理 → 角色管理」里手工勾选。
- **首页轮播图与公告初始为空**，管理员在「内容管理」录入后小程序首页才展示（有意为之，理由见 I-5）。
- 小程序 `utils/request.ts` 的 `API_ORIGIN` 仍是 `http://localhost:8080`：真机预览需改成电脑局域网 IP，上线需换成 HTTPS 域名并在微信公众平台配置 request 合法域名。

## 2026-09-11

### F. 牙科业务模块整体入库，同时下线 game / queue / task 三个旧模块

本节 112 个文件的变更（47 修改 / 21 删除 / 44 新增）**并非本次会话实现**，而是工作区中长期存在但从未提交的既有成果。本次只做两件事：入库前把六道验证门全部跑通，以及如实记录变更构成。各模块的设计意图未在会话中留痕，因此下文按文件与模块客观归类，不揣测动机。

#### F-1. 新增：牙科业务前端 10 个模块（36 个文件）

- **改了什么**：新增 10 个 API 层文件 `apps/web-antd/src/api/{appointment,clinic,consumption,coupon,customer,department,doctor,points,referral,schedule}.ts`，以及对应的 10 个视图目录（共 26 个 `.vue`）。按页面 `table-title` 取证的模块名与文件数：门诊管理 clinic 2、科室管理 department 2、医生管理 doctor 2、医生排班 schedule 2、预约管理 appointment 2、客户管理 customer 3、优惠券模板与发放记录 coupon 3、积分记录与积分规则 points 3、推荐关系与推荐奖励记录 referral 3、消费流水 consumption 4。
- **原因**：既有成果入库。模块间存在交叉引用，例如 `views/consumption/create-modal.vue` 与 `views/coupon/{index,record,form-modal}.vue` 都依赖 `#/api/coupon`，因此这 36 个文件必须整体入库，缺一即构建失败——这正是上一轮不肯单独提交 `coupon/form-modal.vue` 的原因。
- **影响范围**：`views/coupon/form-modal.vue` 中上一轮补的 `validate()` 修复随本节一并入库，E-2 记录的「留在工作区」状态至此消除，四处 `validate()` 修复全部入库。

#### F-2. 新增：后端 7 个 Kotlin 文件与 `server/.gitignore`

- **改了什么**：新增 `admin/route/ConsumptionRoutes.kt`、`admin/route/ReferralRoutes.kt`、`admin/service/AdminReferralService.kt`、`admin/service/ConsumptionAdminService.kt`、`common/ReferralRewardService.kt`、`common/config/SchemaMigration.kt`、`user/route/UserApiErrors.kt`，以及 `server/.gitignore`。
- **原因**：既有成果入库。
- **影响范围**：admin 与 user 两侧路由；`SchemaMigration.kt` 与 `ReferralRewardService.kt` 属 common 层、被多模块共享，`UserApiErrors.kt` 统一 C 端错误响应。

#### F-3. 修改：后端 28 个 Kotlin 文件 + 配置与种子数据

- **改了什么**：`admin/` 下 13 个（`AdminModule.kt`、`auth/RbacPlugin.kt`、`dto/response/BusinessResponse.kt`、`entity/AdminTables.kt`、`route/{Business,Coupon,Dashboard}Routes.kt`、`service/` 下 7 个）、`user/` 下 14 个（`UserModule.kt`、`route/` 下 8 个、`service/` 下 6 个）、`common/BaseService.kt`，另有 `src/main/resources/application.yaml` 与 `test-data.sql`。已跟踪文件合计 +2072 / −3344。
- **原因**：既有成果入库。其中 `ConfigRoutes.kt` 的 `.toList()` 修复已随上一节单独提交，不在本节范围。
- **影响范围**：整个后端。`./gradlew :server:cleanCompileKotlin :server:compileKotlin` 强制重编 BUILD SUCCESSFUL，`:server:test` 同样 BUILD SUCCESSFUL。仅剩一条既有 deprecation 告警：`user/service/FileUploadService.kt:41` 使用了已废弃的 `PartData.FileItem.streamProvider`（阻塞式 InputStream），官方建议改用 `provider()`。属技术债，本次未动。

#### F-4. 删除：game / queue / task 三个旧模块、notification 旧位置与静态路由模块

- **改了什么**：删除 21 个文件——game 模块 9 个（`api/game.ts`、`views/game/detail/{index,sheet-mapping-modal}.vue`、`views/game/list/{clone,create,delete}-modal.vue`、`views/game/list/index.vue`、`e2e/game/{game-detail,game-list}.spec.ts`）、queue 模块 3 个（`api/queue.ts`、`views/queue/{dlq,status}/index.vue`）、task 模块 5 个（`api/task.ts`、`views/task/history/{detail-modal,index}.vue`、`views/task/{schedule,trigger}/index.vue`）、notification 旧位置 3 个（`views/system/notification/{history,rules,rule-form-modal}.vue`）、以及 `router/routes/modules/dashboard.ts`。
- **原因**：game / queue / task 属项目模板遗留，与牙科门诊业务无关；notification 三个文件是迁往 `views/notification/{history,rules}/` 后留下的旧位置副本，新位置的文件本就在版本库中并已修改。删除 `router/routes/modules/dashboard.ts` 后该目录为空，与 `accessMode: 'backend'`（菜单全部由后端 `/menu/all` 下发）一致；`locales/langs/{zh-CN,en-US}/page.json` 同步删掉 dashboard 文案段，同理。
- **影响范围**：`e2e/game/` 两个规格随模块下线一并删除，这是 E 节里 e2e 用例总数保持 94 不变的原因。typecheck 通过说明前端无残留引用。

#### F-5. 修改：前端 17 个文件

- **改了什么**：`api/core/auth.ts`、`api/dashboard.ts`、`api/request.ts`、`layouts/basic.vue`、`locales/langs/{en-US,zh-CN}/page.json`、`preferences.ts`、`views/notification/history/index.vue`、`views/notification/rules/{index,rule-form-modal}.vue`、`views/system/audit/{detail-modal,index}.vue`、`views/system/{config,menu,role,user}/index.vue`，以及 `packages/@core/preferences/__tests__/__snapshots__/config.test.ts.snap`。
- **原因**：既有成果入库。其中两处可以确证：`preferences.ts` 的改动**只新增 3 行注释**，说明 `defaultHomePath: '/dashboard'` 需与后端下发的 `userInfo.homePath` 对齐，值本身未变；快照文件的改动是**修正陈旧快照**——`packages/@core/preferences/src/config.ts` 的实际默认值早已是 `/dashboard`、`companyName: ''`、`companySiteLink: ''`、`date: '2025'`、`settingShow: false`，且该源文件无未提交改动，而快照却仍停留在框架原始的 `/analytics`、`Vben`、`2024`、`true`。
- **影响范围**：快照修正后 `pnpm run test:unit` 的 35 个测试文件 / 310 个测试全通过，其中 `config.test.ts` 通过即为源码与快照一致的确证。

#### F-6. 入库前的六道验证门

| 验证项 | 命令 | 结果 |
| --- | --- | --- |
| 代码风格 | `pnpm run lint` | EXIT=0（oxfmt 1047 文件、oxlint 652 文件 / 217 规则、eslint 均 0 warning 0 error） |
| 依赖与类型 | `pnpm run check` | EXIT=0（typecheck 通过、cspell 475 文件 0 issues；circular 2 处与 dep 5 条为框架既有告警，不阻断） |
| 前端单元测试 | `pnpm run test:unit` | 35 个测试文件 / 310 个测试全通过 |
| 端到端 | `pnpm exec playwright test` | 94 passed / 0 failed / 0 skipped |
| 后端编译 | `./gradlew :server:cleanCompileKotlin :server:compileKotlin` | BUILD SUCCESSFUL（强制重编），1 条既有 deprecation 告警 |
| 后端测试 | `./gradlew :server:test` | BUILD SUCCESSFUL（`compileTestKotlin` 与 `test` 均真实执行） |

两点需要说明。其一，lint / check / test:unit / e2e 四道门扫描的都是磁盘文件而非 git 暂存区，因此它们在本节这批未跟踪文件在场的情况下就已经通过；后端两道门则是本次专门为入库补跑的，第一次执行 `compileKotlin` 时返回 `UP-TO-DATE`（复用缓存产物、等于没验证），改用 `cleanCompileKotlin` 强制重编后才算数。其二，新增的 10 个业务模块目前**没有 e2e 覆盖**（现有 94 个用例集中在 dashboard / system / modal / routing / ui-state），其正确性只有 typecheck、lint 与后端编译/测试保证，功能层面未经浏览器实测。

### G. 清掉 F-6 记下的两项遗留

#### G-1. `FileUploadService.saveFile` 改用非阻塞的 `provider()`

- **改了什么**：`server/src/main/kotlin/user/service/FileUploadService.kt` 中读上传字节的两行（原为 `val inputStream = part.streamProvider()` 加 `val bytes = inputStream.readBytes()`）改为单行 `val bytes = part.provider().toByteArray()`，并新增 `import io.ktor.utils.io.toByteArray`。
- **原因**：`streamProvider` 在 Ktor 3.5.0 已废弃，告警原文是「This API uses blocking InputStream. Please use provider() directly」。它把上传流包成阻塞式 `InputStream`，读的时候线程会一直卡在 socket 上；`provider()` 返回 `ByteReadChannel`，`toByteArray()` 是它的 suspend 扩展，等数据时能让出线程。API 选型是从 Gradle 缓存里的 `ktor-io-jvm-3.5.0.jar` 反编译确认的：`readRemaining()` 在 3.5.0 返回的是 `kotlinx.io.Source`（不是 okio，Ktor 3.x 已换 IO 库），凭印象写 `.buffer().readByteArray()` 会编译失败；而 `ByteReadChannelOperationsKt` 里本来就有 `toByteArray(ByteReadChannel, Continuation)`，直接用最省事。
- **影响范围**：仅 C 端上传端点 `POST /api/v1/files/upload`。`withContext(Dispatchers.IO)` 保留未动——读取虽已非阻塞，但同函数内的 `Files.write(filePath, bytes)` 仍是阻塞文件 IO，去掉会让它跑到默认调度器上。`FileUploadRoutes.kt` 里 `part.release()` 在 `saveFile` 之后调用，读取时机安全，无需改动。

#### G-2. 看板首页用例改等 URL 而非网络静默

- **改了什么**：`client/e2e/dashboard/analytics.spec.ts` 的 `should land on the dashboard when opening the app root`，把 `await base.page.waitForLoadState('networkidle')` 换成 `await base.page.waitForURL(/\/dashboard/, { timeout: 15_000 })`。
- **原因**：这条用例要等的信号本来就是「路由守卫把根路径重定向到看板」，`networkidle` 只是间接等到了它，一旦页面有轮询或长连接就会一直等到超时——E-4 里 notification 16.3 与 route-guard 19.3 正是这么被打红的。取证发现 `playwright-base.ts` 的 `navigateTo` 用的是 `waitUntil: 'domcontentloaded'`，返回时 SPA 守卫还没跑完、URL 仍是 `/`，所以这里的等待是必需的，不能直接删。
- **影响范围**：单个用例。改完该用例耗时从 3.9s 降到 2.1s，因为 `networkidle` 必须额外等满 500ms 的网络静默窗口，而 URL 一变即可返回。后面那句 `expect(page.url()).toContain('/dashboard')` 保留：逻辑上已被 `waitForURL` 蕴含，但它承载的是业务断言与中文失败消息，`waitForURL` 只表达等待条件。

#### G-3. 验证结果与一个验证边界

| 验证项 | 命令 | 结果 |
| --- | --- | --- |
| 后端编译 | `./gradlew :server:cleanCompileKotlin :server:compileKotlin` | BUILD SUCCESSFUL，**F-3 记的那条 deprecation 告警已消失**（日志无任何 `w:` 行） |
| 上传端到端 | curl 走 mock 微信登录取 token 后真实上传 | 上传返回 `size=70` 与原文件一致（字节无截断）；GET 回来的 md5 与原文件逐字节相同；6MB 文件被正确挡下（`文件大小不能超过5MB`）；随后 DELETE 清理成功 |
| 代码风格 | `pnpm run lint` | EXIT=0 |
| 依赖与类型 | `pnpm run check` | EXIT=0（cspell 475 文件 0 issues） |
| 端到端 | `pnpm exec playwright test` | 94 passed / 0 failed / 0 skipped，用例分布与 F 节基线完全一致 |

两点说明。其一，微信登录在 `UserAuthService.wechatLogin` 里是 mock 的（`openid = "mock_openid_${code}"`），任意 code 都会自动建号发 token，因此上传链路可以真实跑通而不必依赖微信侧凭证。这也是本节改上传读取方式的底气：不止编译通过，字节正确性是实测过的。其二，`pnpm run check` 里的 typecheck 这次是 `FULL TURBO` 缓存命中（125ms），原因是 `@vben/web-antd:typecheck` 只扫描 `apps/web-antd/`，而 `client/e2e/` 不在该包内——**本次对 e2e 的改动并未被静态类型检查覆盖**，其正确性靠运行时（94 passed）与 IDE 语言服务验证。`waitForURL` 接 RegExp 加 options 是 Playwright 的合法重载，但这一层保证不如编译强，值得后续补一个覆盖 `e2e/` 的 typecheck 任务。

本节开始时后端与前端 dev server 均已停止（8080 无监听，进程列表里只剩 Gradle 与 Kotlin 编译守护进程），后端按 `./gradlew :server:run` 重新拉起；前端由 `playwright.config.ts` 的 `webServer`（`pnpm dev:antd`，端口 5666，`reuseExistingServer: true`）自动启动，无需手动干预。启动日志中另有一条既有告警：`[Referral]: 未配置 referral.shareBaseUrl，分享链接仍指向占位域名 https://example.com/register，上线前必须替换`，属 F-3 入库代码的配置项，本次未动。

## 2026-09-10

本轮集中修复「工程链路可运行性」与「测试有效性」，共四项（B/D/C/A），并顺带修复两个真实缺陷。

### B. 恢复 monorepo 脚本入口（`pnpm lint` / `format` / `check:*` 全线不可用）

- **改了什么**：新建 `client/scripts/vsh/bin/vsh.mjs` 与 `client/scripts/turbo-run/bin/turbo-run.mjs`，各为两行 shim（`#!/usr/bin/env node` + `import '../dist/index.mjs';`），并赋予可执行权限。
- **原因**：两个包的 `package.json` 都声明了 `bin` 字段，但对应文件在仓库中缺失且从未提交，导致 `node_modules/.bin/vsh`、`.bin/turbo-run` 无法生成。`package.json` 中 `lint`、`format`、`check`、`check:circular`、`check:dep` 等脚本全部以 `vsh` 为入口，因此整条质量链在干净检出后直接崩溃。
- **影响范围**：仅新增文件，不改动任何现有逻辑。恢复后 `pnpm run check` 端到端 EXIT=0（循环依赖检查、依赖检查、38 个包类型检查、cspell 473 个文件）。

### D. 看板真实浏览器实测 + 新增 e2e 规格

- **改了什么**：新建 `client/e2e/dashboard/analytics.spec.ts`（10 个用例），覆盖看板 7 个接口全部返回 200、无错误提示、4 张实时指标卡渲染为数字、留存/推荐统计、4 张 ECharts 画布尺寸非零且非空态、推荐 TOP10、趋势初始 `days=7` 且切换 30 天后重新取数、根路径落到 `/dashboard`、整页截图。
- **原因**：看板此前只有静态代码，从未在真实浏览器中验证过图表是否真的画出来。
- **影响范围**：新增测试文件；实测结果 10/10 全绿，截图确认菜单、营收 ¥190.00、趋势三线双轴、8 家门店柱状图、来源环形图、等级分布、推荐 ¥47,590.00、TOP10 均真实渲染。

### 顺带修复缺陷一：e2e 认证层持久化键名错误（导致整套 e2e 从未可运行）

- **改了什么**：新建 `client/e2e/fixtures/app-storage.ts`，从 `apps/web-antd/.env` 的 `VITE_APP_NAMESPACE` 与 `package.json` 的 `version` 动态推导持久化键；修正 `client/e2e/global-setup.ts` 与 `client/e2e/fixtures/auth.fixture.ts` 改用该 helper。
- **原因**：两处旧代码把 token 写在 `vben-web-antd-access-store`，而 Vben 实际键名规则是 `${namespace}-${version}-${env}-${storeId}`，即 `vben-web-antd-5.7.0-dev-core-access`。键名不匹配使注入的登录态完全失效，所有测试都被重定向到 `/auth/login`。
- **影响范围**：e2e 基础设施。修复前全套 0 通过；修复后全量套件 62 通过 / 29 失败 / 3 跳过。采用动态推导而非硬编码版本号，避免版本升级后再次失效。

### 顺带修复缺陷二：`useEcharts` 空数据时每 30ms 无限重试

- **改了什么**：`client/apps/web-antd/src/views/dashboard/analytics/index.vue` 的 `renderCharts` 增加判空守卫，门店/来源/等级三张图在无数据时直接跳过渲染。
- **原因**：无数据时模板中的 `<Empty>` 会顶掉图表容器，容器 ref 变为 `undefined`；`useEcharts` 内部 `chartRef.value?.offsetHeight === 0` 对 `undefined` 求值得 `false`，随后 `isElHidden(null)` 为 `true`，于是进入每 30ms 一次且永不 resolve 的重试循环，使 `Promise.all` 挂死并遗留常驻定时器。
- **影响范围**：看板页面。该文件同时承载上一轮未提交的看板重构改动，文件粒度无法与本次守卫拆分。

### C. 清理两个失效 e2e 文件

- **改了什么**：删除 `client/e2e/system/inspect-menu.spec.ts`；将 `client/e2e/ui-state/ui-state.spec.ts` 从 472 行的 game 模块绑定完全重写为约 160 行、承载于看板的 22.1–22.3 三个用例（骨架屏、空态、错误提示与优雅降级）。
- **原因**：`inspect-menu.spec.ts` 只打印菜单结构、无任何断言，其覆盖范围已被 `menu-management.spec.ts` 的 15 个真实测试完全包含；`ui-state.spec.ts` 测试的 game 模块已在上一轮重构中删除，整个文件不可能通过。
- **影响范围**：重写后 3/3 全绿。文件中已注明 22.4 由 `config.spec.ts` 的 Req 15.6 覆盖，22.5–22.7 随 game 模块删除而作废。

### A. 清理 `pnpm-workspace.yaml` 未使用的 catalog 条目

- **改了什么**：从 `client/pnpm-workspace.yaml` 删除 17 条未被任何 workspace 包引用的 catalog 条目：`@changesets/changelog-github`、`@changesets/cli`、`@faker-js/faker`、`@nolebase/vitepress-plugin-git-changelog`、`@tanstack/vue-query`、`@types/jsonwebtoken`、`@vite-pwa/vitepress`、`antdv-next`、`element-plus`、`h3`、`jsonwebtoken`、`medium-zoom`、`naive-ui`、`tdesign-vue-next`、`unplugin-element-plus`、`vitepress`、`vitepress-plugin-group-icons`。保留仍在使用的 `@changesets/git`。
- **原因**：eslint 的 `yaml-no-unused-catalog-item` 规则对此报告 17 项错误，使 `pnpm lint` 恒定失败。
- **影响范围**：`pnpm-lock.yaml` 无需重生成——未使用的 catalog 条目本就不会进入锁文件，`pnpm install --frozen-lockfile` EXIT=0 已证明二者一致。清理后 `pnpm run lint` **首次全绿**（oxfmt 1045 个文件、oxlint 650 个文件 / 217 条规则均 0 warning 0 error），`pnpm run check` EXIT=0。

### 遗留问题（本轮未修，均为既有缺陷）

全量 e2e 基线为 62 通过 / 29 失败 / 3 跳过。这 29 个失败分布在 6 个本轮未改动的规格文件中，此前被认证层缺陷完全掩盖，根因已定位：

1. **`e2e/system/notification.spec.ts`（10 个）**：通知规则与历史表实际返回 0 条记录，页面显示「暂无数据 / 共 0 条记录」，vxe-table 的 `.vxe-table--body` 因高度为 0 被 Playwright 判定 hidden，`beforeEach` 等待其 visible 直接超时。表头 7 列其实全部正确渲染（Req 16.1 本可通过）。此外 Req 16.2 等用例在 `beforeEach` 导航之后才安装 `page.route` mock，真实空响应已先加载完毕，mock 时序错误。
2. **`e2e/system/menu-management.spec.ts`（9 个）**：vxe-table 的固定列会额外渲染一张 `<table class="vxe-table--body">`，导致该选择器触发 strict mode violation；而 `.first()` 命中的是左侧冻结表，其中不含「编辑 / 删除」按钮，相关点击全部超时。
3. **`e2e/modal/modal-interaction.spec.ts`（6 个）**：定位器依赖 `[role="dialog"]` 的祖先带 `ant-modal-wrap` 或 `vben-modal` 类名，实际 DOM 不匹配。
4. **`e2e/system/user-management.spec.ts`（2 个）、`role-management.spec.ts`（1 个）**：以「对话框内最后一个按钮」或 `/确定|确认/` 定位提交按钮并等待写接口，点击超时。
5. **`e2e/routing/route-guard.spec.ts`（1 个）**：Req 19.4 用全新无登录态上下文直接访问 `/system/user`，10 秒内未跳转到 `/auth/login`。该用例自建 context，不受本轮认证层修复影响，属既有失败；同文件内「先清空 localStorage 再访问」的同类用例通过，两者差异值得进一步排查。

另有框架级告警（不阻断 `check`）：`check:circular` 报框架内 2 处循环依赖，`check:dep` 报 5 条未使用依赖，`publint` EXIT=1（46 条，未纳入 `check` 链）。

### E. e2e 全量转绿：修完上述遗留失败与 3 个假跳过

上一节记录的基线是 62 通过 / 29 失败 / 3 跳过。本轮全部修完，最终基线为 **94 通过 / 0 失败 / 0 跳过（约 2.5 分钟）**，`pnpm run lint` 与 `pnpm run check` 均 EXIT=0（typecheck 通过、cspell 475 个文件 0 issues）。

#### E-1. 把反复打红测试的结构性坑收敛进两个 fixture

- **改了什么**：新增 `client/e2e/fixtures/dialog.ts`（9 条取证结论 + `dialog` / `dialogOverlay` / `dialogCloseButton` / `dialogConfirmButton` / `dialogCancelButton` / `waitDialogSettled` / `collapseSelect`）与 `client/e2e/fixtures/grid.ts`（5 条取证结论 + `waitGridReady` / `gridRows` / `waitGridRows` / `expectTableColumns` / `gridActionButton` / `expandAllTreeNodes`）；`playwright-base.ts` 精简为 55 行，删掉 `Selectors` 常量、`loginAs` 与 15 个零引用 helper。
- **原因**：定位器此前散落在各规格文件里各猜一套，同一批 DOM 事实被反复重新发现。其中数条是硬事实，写进注释后不必再猜：Vben Modal 底层是 reka-ui Dialog 而非 antd Modal（`.ant-modal-wrap` 计数恒为 0，遮罩是弹窗的**兄弟**节点 `[data-dismissable-modal]` 而不是祖先）；`[class*="close"]` 会误命中 Tailwind 的 `data-[state=closed]:` 类名；antd Button 在两个中文字符之间插空格，确认键可访问名是「确 认」/「确 定」，`/确定|确认/` 两个都匹配不到；弹窗内按钮实测顺序是 `[全屏, 取 消, 确 认, 关闭图标]`，`.last()` 命中的是关闭图标；`okType:'danger'` 只渲染 `ant-btn-dangerous` 而不带 `ant-btn-primary`。
- **影响范围**：全部 e2e 规格文件。

#### E-2. 两个真实的生产缺陷

- **改了什么**：其一，`server/src/main/kotlin/admin/route/ConfigRoutes.kt` 的 notifications 查询补 `.toList()`（该文件本轮仅此一行改动）。其二，4 个表单弹窗的 `onConfirm` 补上 `const { valid } = await formApi.validate(); if (!valid) return;`，分别为 `views/system/user/form-modal.vue`、`views/system/role/form-modal.vue`、`views/system/menu/form-modal.vue`、`views/coupon/form-modal.vue`。
- **原因**：前者 R2DBC 的 Flow 未终止收集，接口返回空；后者表单声明了 `required` 规则却从不校验，点「确认」会把空表单直接提交到后端。
- **影响范围**：配置接口的通知列表；4 个新建/编辑弹窗。其中 `views/coupon/form-modal.vue` 位于整个未跟踪的 `views/coupon/` 目录内（配套的 `api/coupon.ts` 同样未跟踪），单独入库会让该目录在版本库中残缺、`import` 指向不存在的文件、干净检出后构建失败，因此这一处**改动保留在工作区、本轮未提交**，待 coupon 模块整体入库时一并带上。另 3 处已入库。

#### E-3. 三个「假绿 / 假跳过」：用例从未真正执行过

- **改了什么**：其一，`role-management.spec.ts` Req 10.8 原先以 `test.skip()` 兜底，而种子库里只有 `super_admin` 一个系统角色，导致该用例**永久跳过**；现加 `mockRoleList()` 造出一个非系统角色并删掉 skip。其二，`user-management.spec.ts` Req 7.7 / 7.8 用 `.vxe-table--body .vxe-body--row` 定位行，该选择器会把主表与固定列冻结表的行**一起**匹配（行数翻倍），`nth(1)` 落到只有操作列的冻结行、找不到状态开关，随后 `isVisible().catch(() => false)` + `test.skip()` 把失败变成静默跳过；现改用 `gridRows()` + `waitGridRows()` 并换成硬断言。其三，Req 10.11 的 `expect(foundSystemRole || foundNonSystemRole).toBe(true)` 是「两类角色命中一类就算过」的弱断言；现改为系统角色与非系统角色两类都必须验到。
- **原因**：上一节基线里那 3 个 skipped 正是这三个用例。它们看着不红，实际一次都没跑过，覆盖率是虚的。
- **影响范围**：3 个用例由「跳过」转为真实执行并通过。

#### E-4. 清除 `networkidle` 与固定 sleep

- **改了什么**：e2e 里 15 处 `waitUntil:'networkidle'` 换成 `domcontentloaded`（`notification.spec.ts` 5 处、`audit-log.spec.ts` 4 处、`route-guard.spec.ts` 6 处含 `goBack`）；`route-guard.spec.ts` Req 19.3 重写为 `waitForResponse('/menu/all')` + `expect.poll` 判 403，并因需冷启动两次应用而显式 `setTimeout(60_000)`；Req 19.5 / 19.6 的 `waitForTimeout(3000)` 与 `(2000)` 换成等待 `aside` 的 `attached` 状态。
- **原因**：Vite dev server 的 HMR 长连接使 `networkidle` 永远等不到，多 worker 并发时尤其明显——它已实际打红 notification Req 16.3 与 route-guard Req 19.3（30s 超时，且报错被算到 `finally` 的 `context.close()` 上，完全指不到真正原因）。固定 sleep 则是把不确定性藏在时间里。
- **影响范围**：Req 19.3 从 30s 超时降到约 6s 通过。剩 `dashboard/analytics.spec.ts` 一处 `waitForLoadState('networkidle')` 未动，该用例稳定通过（约 4s）。

#### E-5. 两个由 `count()` 即时快照引起的竞态

- **改了什么**：其一，`menu-management.spec.ts` 树结构用例改为先 `expect(treeNodes.first()).toBeVisible()` 再 `count()`，`expandAllTreeNodes()` 开头补 `waitGridRows()`。其二，新增 `expectTableColumns()`，替换掉 7 处「先 `headerCells.count()` 再逐个 `nth(i).textContent()` 收集文案」的重复写法（`user` / `role` / `menu` / `config` / `audit-log` 各 1 处，`notification` 2 处）。
- **原因**：`locator.count()` 是即时快照、不会自动等待，而 `waitGridReady()` 只保证表头（同步渲染）、数据要等 XHR。这有两个失败方向：数据未到时 `count()` 读到 0，函数静默地什么都不做，调用方随后断言子节点必然失败；数据到达后 vxe 重排表头（固定列拆进冻结表），`count()` 读到的瞬时数量反而**大于**最终数量，`nth(i)` 永远等不到、直接撞满 30s 超时。后者在角色列表 Req 10.1 上表现为**单跑必挂、四个 worker 并发时侥幸通过**。
- **影响范围**：`expectTableColumns()` 对 vxe 与 antd 两种表头都加了 `:visible` 过滤——固定列拆出的那份表头副本是 hidden 的且在 DOM 里排在可见副本之前，不过滤就会让 `.first()` 稳定命中隐藏元素（这一点在全量跑时实际打红了 user Req 7.1 与 menu Req 12.1，已修）。角色列表 Req 10.1 经 `--repeat-each=5` 复验 5/5 通过（含 4 次冷启动、6.7s；修复前同条件 30.1s 超时）。

#### E-6. 弹窗相关的两个既有测试缺陷

- **改了什么**：`modal-interaction.spec.ts` Req 20.1 在量 `boundingBox()` 前补 `waitDialogSettled()`；Req 20.5 与 `user-management.spec.ts` Req 7.3 把收下拉的 `keyboard.press('Escape')` 换成 `collapseSelect()`。
- **原因**：其一，`DialogContent.vue` 默认 `animationType:'slide'` 且 `modal.vue` 给了 `duration-300`，进场动画 `slide-in-from-top-[48%]` + `zoom-in-95` 持续 300ms，动画跑到约 93% 时量到的 y 仍比最终的 `top-[10vh]` 高 18.37px，即量到的是中间态而非布局事实。其二，reka-ui Dialog 同样监听 Escape（`modal.vue` 的 `@escape-key-down`），弹窗开着时按 Escape 收 antd 下拉会把弹窗一起关掉，失败快照里根本不存在 dialog，后续等确认键与刷新请求自然全部落空。这两处此前被「`.last()` 点到关闭图标」的缺陷掩盖着。
- **影响范围**：3 个用例。`collapseSelect()` 采用「再点一次 select 自身来 toggle 关闭」而不是点击弹窗标题，因为 rc-select 的面板永远贴在 selector 上方或下方、不会盖住它，而向上弹出的面板有可能遮住标题。

#### 本轮明确未改动的事项

- **`redirect` 双重编码**：`encodeURIComponent` 写入叠加 Vue Router 自动编码，URL 里出现 `%252F`；读取时自动解码再叠加 `decodeURIComponent`，还原结果正确。编解码对称抵消，**属冗余而非缺陷**，本轮不改。route-guard 里 15 处相关字样全是注释与 mock，无断言依赖编码形式。
- **工作区既有重构**：`git status` 中另有 100 余条与本轮无关的改动（game 模块整体下线 9 个删除，含 `api/game.ts`、6 个 `views/game/**/*.vue`、2 个 `e2e/game/*.spec.ts`；牙科业务后端 28 个 `.kt` 修改 + 7 个新增；notification 从 `views/system/` 迁至 `views/` 等），按约定完全未触碰，本轮提交只含上述路径。因此 e2e 用例总数由 94 保持不变，`e2e/game/` 的两个规格随模块下线一并删除、不在本轮范围内。
- **4 个纯格式化文件**：`e2e/system/config.spec.ts`、`e2e/tsconfig.json`、`playwright.config.ts`、`client/package.json` 的改动全部是 oxfmt / eslint 的自动产物、**零语义变化**（import 排序、printWidth 80 拆行、JSON key 重排、`15000`→`15_000`、删空行），随本轮一并入库，避免下次任何人跑 `format` 都重现同一份 diff。
