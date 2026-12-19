# zongren-service · 宗人（C 端客户身份与多设备会话认证中心）

> **星垣 · 天市经营域（`tianshi`）**
> 星官出处：天市垣「宗人」四星（蛇夫座），古掌录名籍、辨谱系。与紫微垣掌内部企业职员权柄的「天权（`tianquan`）」形成 **内天权（ToB Workforce IAM）、外宗人（ToC Customer CIAM）** 的对仗隔离体系。

## 核心职责

`zongren-service` 是星垣平台面向 C 端消费者产品（如 `Smart Reader` 桌面文献阅读器及后续自营/租户 C 端应用）的统一客户身份与认证服务，采用 **Stellar-Enclosure COLA-Web 7 模块架构**（JDK 25 + Spring Boot 4）：

1. **ToB / ToC 物理与密码学隔离**：
   - 独立客户身份模型（`zr_client_app`、`zr_customer`、`zr_customer_identity`、`zr_customer_device`、`zr_auth_code`），与天权企业内部自然人/职员表（`tq_user` / `tq_staff`）完全隔离。
   - 独立 RS256 签名密钥对与公开 JWKS 端点（`/oauth2/jwks`、`iss = https://zongren.stellar.internal`、`sub_type = CUSTOMER`、`aud = ["stellar-toc"]`），从密码学层面杜绝 C 端令牌越权访问企业管理后台。
2. **多通道 C 端注册与登录**：
   - **邮箱验证码无密码注册/登录（Email OTP）** 与 **邮箱 + 密码登录**（自动识别 `.edu` / `.edu.cn` / `.ac.jp` / `.ac.uk` 等学术邮箱并标记教育认证资格）。
   - **OAuth 2.1 Authorization Code + PKCE**（面向 `Smart Reader` TS + Rust 原生桌面客户端系统浏览器回调及三方身份扩展，兼容本地 Loopback 与自定义 URI Scheme）。
   - **多身份绑定**：单个客户账号支持绑定邮箱密码、邮箱 OTP 与外部 OAuth 身份（GitHub / Google / Apple）。
3. **多设备双 JWT 会话治理**：
   - Redis Hash 会话存储 `stellar:zr:sess:{tid}:{cid}`，以 `{channel}:{deviceId}` 为槽位并支持单槽位 `HEXPIRE` 过期与刷新令牌旋转防重放。
   - 联动「帛度（`bodu`）」会员权益的 `max_online_devices`（如免费版 2 台、专业版 5 台），超限时自动淘汰最早未活跃设备，支持客户自助查看与踢出设备。
4. **三平面 RESTful 接口**：
   - **C 端应用面**（`/api/v1/zongren/app/**`、`/oauth2/**`）：供 `Smart Reader` 等客户端注册、登录、刷新双 JWT、管理个人资料与在线设备。
   - **运营管理面**（`/api/v1/zongren/admin/**`）：复用天权企业职员 JWT 鉴权，供运营人员在星垣 Portal 工作台管理 C 端客户列表、接入应用与设备会话。
   - **内部服务面**（`/api/v1/zongren/internal/**`）：复用天权 OAuth2 `client_credentials` M2M JWT，供 `帛度`、`列肆` 查询核验客户摘要与学术认证状态。

## COLA-Web 模块结构

- `zongren-service-common`：统一 REST 响应契约、错误码与多语言消息辅助（支持 `Accept-Language: zh-CN / en-US`）。
- `zongren-service-facade`：对外 DTO / VO 契约。
- `zongren-service-domain`：客户账号、学术邮箱识别、PKCE 校验、多设备槽位淘汰策略与领域网关端口。
- `zongren-service-application`：C 端认证用例、客户自助档案用例与运营管理编排。
- `zongren-service-infrastructure`：Spring JDBC 数据库 Schema 自动初始化、PostgreSQL JDBC 持久化、独立 RS256 JWT 签发与 Redis 多设备会话实现。
- `zongren-service-adapter`：三平面安全过滤链与标准 RESTful 控制器、OpenAPI 3.1 接口目录上报。
- `zongren-service-starter`：Spring Boot 启动入口与集成测试。

## 本地验证

```bash
./mvnw -B -ntp clean verify
```
