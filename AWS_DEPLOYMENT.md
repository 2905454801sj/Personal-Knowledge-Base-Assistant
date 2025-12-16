# AWS 部署方案 - PersonalKnowledgeBaseAssistant

本文档提供从零开始在 AWS 上部署本项目的完整指南。

---

## 第一部分：AWS 账户准备

### 1.1 创建 AWS 账户

1. 访问 https://aws.amazon.com/
2. 点击 **"创建 AWS 账户"**
3. 填写邮箱、密码、账户名称
4. 选择账户类型：**个人**
5. 填写联系信息和付款方式（需要信用卡，但免费套餐内不会扣费）
6. 完成身份验证（手机验证码）
7. 选择支持计划：**基本支持 - 免费**

### 1.2 获取 API 密钥

在部署前，请先获取以下 API 密钥：

| API | 用途 | 获取地址 | 免费额度 |
|-----|------|----------|----------|
| **Jina** | Embedding | https://jina.ai/embeddings/ | 100 万 tokens/月（永久） |
| **DeepSeek** | LLM | https://platform.deepseek.com/ | 按量付费（很便宜） |

### 1.3 AWS 免费套餐说明

新账户首年可享受以下免费资源：

| 资源 | 免费额度 | 有效期 |
|------|----------|--------|
| EC2 t2.micro | 750 小时/月 | 首年 |
| EBS gp2 30GB | 免费 | 首年 |
| 数据传输 | 100GB/月 出站 | 永久 |
| S3 | 5GB 存储 | 首年 |

---

## 第二部分：免费套餐部署（推荐）

### 2.1 架构说明

由于 t2.micro 仅有 **1GB 内存**，无法运行本地 Embedding 模型，我们使用 **Jina API** 替代：

```
┌─────────────────────────────────────────────────────────┐
│                    AWS Free Tier                         │
│  ┌─────────────────────────────────────────────────┐    │
│  │           EC2 t2.micro (1GB RAM)                │    │
│  │  ┌───────────────┐    ┌───────────────────┐    │    │
│  │  │  Java :8888   │───▶│  Python :5000     │    │    │
│  │  │  Spring Boot  │    │  Flask + ChromaDB │    │    │
│  │  └───────────────┘    └─────────┬─────────┘    │    │
│  │                                 │              │    │
│  │                                 ▼              │    │
│  │                    ┌───────────────────┐      │    │
│  │                    │ Jina Embedding API│      │    │
│  │                    │ (免费 100万/月)   │      │    │
│  │                    └───────────────────┘      │    │
│  └─────────────────────────────────────────────────┘    │
│                                                         │
│  外部: DeepSeek API (LLM)                               │
└─────────────────────────────────────────────────────────┘
```

### 2.2 创建 EC2 实例

#### 方式 A：通过 AWS Console（推荐新手）

1. 登录 AWS Console：https://console.aws.amazon.com/
2. 搜索并进入 **EC2** 服务
3. 点击 **"启动实例"**
4. 配置如下：

| 配置项 | 值 |
|--------|-----|
| 名称 | `kb-assistant` |
| AMI | Amazon Linux 2023 AMI |
| 实例类型 | **t2.micro**（免费套餐） |
| 密钥对 | 创建新密钥对，下载 `.pem` 文件 |
| 网络设置 | 允许 SSH (22) 和 HTTP (8888) |
| 存储 | 30 GiB gp2（免费套餐上限） |

5. 点击 **"启动实例"**
6. 等待实例状态变为 **"运行中"**
7. 记录 **公有 IPv4 地址**

#### 方式 B：通过 AWS CLI

```bash
# 安装 AWS CLI（如未安装）
# Windows: https://awscli.amazonaws.com/AWSCLIV2.msi
# Mac: brew install awscli

# 配置凭证
aws configure
# 输入 Access Key ID、Secret Access Key、区域（如 ap-northeast-1）

# 创建密钥对
aws ec2 create-key-pair --key-name kb-key --query 'KeyMaterial' --output text > kb-key.pem
chmod 400 kb-key.pem

# 创建安全组
aws ec2 create-security-group --group-name kb-sg --description "KB Assistant Security Group"
aws ec2 authorize-security-group-ingress --group-name kb-sg --protocol tcp --port 22 --cidr 0.0.0.0/0
aws ec2 authorize-security-group-ingress --group-name kb-sg --protocol tcp --port 8888 --cidr 0.0.0.0/0

# 创建实例
aws ec2 run-instances \
  --image-id ami-0c55b159cbfafe1f0 \
  --instance-type t2.micro \
  --key-name kb-key \
  --security-groups kb-sg \
  --block-device-mappings '[{"DeviceName":"/dev/xvda","Ebs":{"VolumeSize":30,"VolumeType":"gp2"}}]' \
  --tag-specifications 'ResourceType=instance,Tags=[{Key=Name,Value=kb-assistant}]'
```

### 2.3 连接到实例

```bash
# 使用 SSH 连接（替换 <public-ip> 为实际 IP）
ssh -i kb-key.pem ec2-user@<public-ip>

# Windows 用户可使用 PuTTY 或 Windows Terminal
```

### 2.4 安装依赖

```bash
# 更新系统
sudo yum update -y

# 安装 Java 17
sudo yum install java-17-amazon-corretto-devel -y
java -version  # 验证安装

![installJDK17.png](2_4.png)
# 安装 Python 3.9
sudo yum install python3 python3-pip -y
python3 --version  # 验证安装
![installPython.png](installPython.png)
# 安装 Git
sudo yum install git -y
```
![img_1.png](img_1.png)### 2.5 部署应用

```bash
# 克隆项目（替换为你的仓库地址）
sudo mkdir -p /opt/kb-assistant
sudo chown ec2-user:ec2-user /opt/kb-assistant
git clone <your-repo-url> /opt/kb-assistant
cd /opt/kb-assistant

# 安装 Python 依赖（API 模式不需要 torch）
cd python
pip3 install flask chromadb requests --user
cd ..

# 创建数据目录
sudo mkdir -p /data/ai-kb-uploads
sudo chown ec2-user:ec2-user /data/ai-kb-uploads
```

### 2.6 上传 JAR 文件

在本地机器上构建并上传：

```bash
# 本地构建
mvn clean package -DskipTests

# 上传到 EC2
scp -i kb-key.pem target/PersonalKnowledgeBaseAssistant-1.0.0.jar ec2-user@<public-ip>:/opt/kb-assistant/
```

### 2.7 配置环境变量

```bash
# 创建环境配置文件
cat > /opt/kb-assistant/.env << 'EOF'
# ========== LLM 配置 ==========
DEEPSEEK_API_KEY=your-deepseek-api-key

# ========== Embedding 配置（使用 Jina 免费 API）==========
EMBEDDING_MODE=api
EMBEDDING_API_PROVIDER=jina
EMBEDDING_API_URL=https://api.jina.ai/v1/embeddings
EMBEDDING_API_KEY=your-jina-api-key
EMBEDDING_API_MODEL=jina-embeddings-v3

# ========== 应用配置 ==========
APP_UPLOAD_DIRECTORY=/data/ai-kb-uploads
APP_PYTHON_EMBEDDING_SERVICE_URL=http://localhost:5000
EOF

# 加载环境变量
source /opt/kb-assistant/.env
```

### 2.8 创建 Systemd 服务

**Python 服务** (`/etc/systemd/system/kb-python.service`)：

```bash
sudo tee /etc/systemd/system/kb-python.service << 'EOF'
[Unit]
Description=KB Python Embedding Service
After=network.target

[Service]
Type=simple
User=ec2-user
WorkingDirectory=/opt/kb-assistant/python
EnvironmentFile=/opt/kb-assistant/.env
ExecStart=/usr/bin/python3 embedding_service.py
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
EOF
```

**Java 服务** (`/etc/systemd/system/kb-java.service`)：

```bash
sudo tee /etc/systemd/system/kb-java.service << 'EOF'
[Unit]
Description=KB Java API Service
After=network.target kb-python.service
Requires=kb-python.service

[Service]
Type=simple
User=ec2-user
WorkingDirectory=/opt/kb-assistant
EnvironmentFile=/opt/kb-assistant/.env
ExecStart=/usr/bin/java -Xmx512m -jar PersonalKnowledgeBaseAssistant-1.0.0.jar --spring.profiles.active=prod
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
EOF
```

### 2.9 启动服务

```bash
# 重新加载 systemd
sudo systemctl daemon-reload

# 启用开机自启
sudo systemctl enable kb-python kb-java

# 启动服务
sudo systemctl start kb-python
sleep 10  # 等待 Python 服务启动
sudo systemctl start kb-java

# 检查状态
sudo systemctl status kb-python kb-java
```

### 2.10 验证部署

```bash
# 检查服务是否运行
curl http://localhost:8888/api/system/health

# 从外部访问（替换 <public-ip>）
curl http://<public-ip>:8888/api/system/health
```

### 2.11 成本估算

| 项目 | 成本 |
|------|------|
| EC2 t2.micro | **$0**（首年免费） |
| EBS 30GB | **$0**（首年免费） |
| Jina Embedding API | **$0**（100 万 tokens/月免费） |
| DeepSeek API | **约 ¥0.001/千 tokens** |
| **总计** | **约 $0/月**（首年） |

---

## 第三部分：生产环境部署（付费）

如需更高性能，可选择以下配置：

### 3.1 推荐配置

| 资源 | 规格 | 月成本 |
|------|------|--------|
| EC2 | g4dn.xlarge (GPU) | ~$380 |
| 或 EC2 | c6i.2xlarge (CPU) | ~$250 |
| EBS | 100GB gp3 | ~$10 |

### 3.2 架构图

```
┌─────────────────────────────────────────────────────────────┐
│                        AWS Cloud                             │
│  ┌─────────────┐    ┌─────────────┐    ┌─────────────────┐  │
│  │   ALB/NLB   │───▶│  EC2 / ECS  │───▶│  EBS (Storage)  │  │
│  │  (可选)     │    │             │    │  - uploads      │  │
│  └─────────────┘    │  ┌───────┐  │    │  - chroma_db    │  │
│                     │  │ Java  │  │    └─────────────────┘  │
│                     │  │ :8888 │  │                         │
│                     │  └───┬───┘  │    ┌─────────────────┐  │
│                     │      │      │    │  S3 (可选)      │  │
│                     │  ┌───▼───┐  │    │  - 模型缓存     │  │
│                     │  │Python │  │    │  - 文档备份     │  │
│                     │  │ :5000 │  │    └─────────────────┘  │
│                     │  └───────┘  │                         │
│                     └─────────────┘                         │
│                                                             │
│  外部依赖: DeepSeek API (LLM)                               │
└─────────────────────────────────────────────────────────────┘
```

## 组件说明

| 组件 | 技术栈 | 端口 | 说明 |
|------|--------|------|------|
| Java 后端 | Spring Boot 3.2 | 8888 | REST API 服务 |
| Python 服务 | Flask + BGE-M3 | 5000 | Embedding + ChromaDB |
| 向量数据库 | ChromaDB | 本地文件 | 持久化存储 |
| LLM | DeepSeek API | 外部 | 文档问答生成 |

---

## 方案一：EC2 单机部署（推荐入门）

### 适用场景
- 开发/测试环境
- 小规模生产（<100 并发）
- 成本敏感

### 推荐配置

| 资源 | 规格 | 说明 |
|------|------|------|
| EC2 实例 | **g4dn.xlarge** 或 **g5.xlarge** | GPU 加速 embedding |
| 或 CPU 实例 | **c6i.2xlarge** (8vCPU, 16GB) | 无 GPU，速度较慢 |
| EBS | 100GB gp3 | 系统 + 模型 + 数据 |
| 安全组 | 入站 8888 (API) | 仅开放必要端口 |

### 部署步骤

#### 1. 创建 EC2 实例

```bash
# 使用 AWS CLI 创建实例（Amazon Linux 2023）
aws ec2 run-instances \
  --image-id ami-0c55b159cbfafe1f0 \
  --instance-type g4dn.xlarge \
  --key-name your-key-pair \
  --security-group-ids sg-xxxxxxxx \
  --block-device-mappings '[{"DeviceName":"/dev/xvda","Ebs":{"VolumeSize":100,"VolumeType":"gp3"}}]' \
  --tag-specifications 'ResourceType=instance,Tags=[{Key=Name,Value=kb-assistant}]'
```

#### 2. 安装依赖

```bash
# 连接到实例
ssh -i your-key.pem ec2-user@<public-ip>

# 更新系统
sudo yum update -y

# 安装 Java 17
sudo yum install java-17-amazon-corretto-devel -y

# 安装 Python 3.11
sudo yum install python3.11 python3.11-pip -y

# 安装 Git 和 Maven
sudo yum install git maven -y

# (可选) 安装 NVIDIA 驱动 (GPU 实例)
sudo yum install -y nvidia-driver-latest-dkms
```

#### 3. 部署应用

```bash
# 克隆项目
git clone <your-repo-url> /opt/kb-assistant
cd /opt/kb-assistant

# 安装 Python 依赖
cd python
pip3.11 install -r requirements.txt

# 预下载 BGE-M3 模型（约 2GB）
python3.11 -c "from sentence_transformers import SentenceTransformer; SentenceTransformer('BAAI/bge-m3')"

# 构建 Java 应用
cd ..
mvn clean package -DskipTests

# 创建数据目录
mkdir -p /data/ai-kb-uploads
mkdir -p /opt/kb-assistant/python/chroma_db
```

#### 4. 配置环境变量

```bash
# 创建环境配置文件
cat > /opt/kb-assistant/.env << 'EOF'
# LLM API Key
DEEPSEEK_API_KEY=your-deepseek-api-key

# Embedding 配置
EMBEDDING_MODE=local
EMBEDDING_MODEL_NAME=BAAI/bge-m3

# 应用配置
APP_UPLOAD_DIRECTORY=/data/ai-kb-uploads
EOF
```

#### 5. 创建 Systemd 服务

**Java 服务** (`/etc/systemd/system/kb-java.service`):
```ini
[Unit]
Description=Knowledge Base Java Service
After=network.target kb-python.service
Requires=kb-python.service

[Service]
Type=simple
User=ec2-user
WorkingDirectory=/opt/kb-assistant
EnvironmentFile=/opt/kb-assistant/.env
ExecStart=/usr/bin/java -jar -Xmx4g target/PersonalKnowledgeBaseAssistant-1.0.0.jar
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
```

**Python 服务** (`/etc/systemd/system/kb-python.service`):
```ini
[Unit]
Description=Knowledge Base Python Embedding Service
After=network.target

[Service]
Type=simple
User=ec2-user
WorkingDirectory=/opt/kb-assistant/python
EnvironmentFile=/opt/kb-assistant/.env
ExecStart=/usr/bin/python3.11 embedding_service.py
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
```

#### 6. 启动服务

```bash
sudo systemctl daemon-reload
sudo systemctl enable kb-python kb-java
sudo systemctl start kb-python
sudo systemctl start kb-java

# 检查状态
sudo systemctl status kb-python kb-java
```

---

## 方案二：Docker + ECS 部署（推荐生产）

### 适用场景
- 生产环境
- 需要弹性伸缩
- 多实例部署

### Dockerfile

**Java 服务** (`Dockerfile.java`):
```dockerfile
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app
COPY target/PersonalKnowledgeBaseAssistant-1.0.0.jar app.jar

ENV JAVA_OPTS="-Xmx4g -Xms2g"

EXPOSE 8888
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```

**Python 服务** (`Dockerfile.python`):
```dockerfile
FROM python:3.11-slim

WORKDIR /app

# 安装依赖
COPY python/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# 预下载模型
RUN python -c "from sentence_transformers import SentenceTransformer; SentenceTransformer('BAAI/bge-m3')"

COPY python/ .

ENV EMBEDDING_MODE=local
ENV EMBEDDING_MODEL_NAME=BAAI/bge-m3

EXPOSE 5000
CMD ["python", "embedding_service.py"]
```

### Docker Compose（本地测试）

```yaml
version: '3.8'

services:
  python-embedding:
    build:
      context: .
      dockerfile: Dockerfile.python
    ports:
      - "5000:5000"
    volumes:
      - chroma_data:/app/chroma_db
    environment:
      - EMBEDDING_MODE=local
      - EMBEDDING_MODEL_NAME=BAAI/bge-m3
    deploy:
      resources:
        reservations:
          devices:
            - driver: nvidia
              count: 1
              capabilities: [gpu]

  java-api:
    build:
      context: .
      dockerfile: Dockerfile.java
    ports:
      - "8888:8888"
    volumes:
      - upload_data:/data/uploads
    environment:
      - DEEPSEEK_API_KEY=${DEEPSEEK_API_KEY}
      - APP_UPLOAD_DIRECTORY=/data/uploads
      - APP_PYTHON_EMBEDDING_SERVICE_URL=http://python-embedding:5000
    depends_on:
      - python-embedding

volumes:
  chroma_data:
  upload_data:
```

### ECS 部署步骤

1. **创建 ECR 仓库**
```bash
aws ecr create-repository --repository-name kb-java
aws ecr create-repository --repository-name kb-python
```

2. **构建并推送镜像**
```bash
# 登录 ECR
aws ecr get-login-password | docker login --username AWS --password-stdin <account>.dkr.ecr.<region>.amazonaws.com

# 构建并推送
docker build -f Dockerfile.java -t kb-java .
docker tag kb-java:latest <account>.dkr.ecr.<region>.amazonaws.com/kb-java:latest
docker push <account>.dkr.ecr.<region>.amazonaws.com/kb-java:latest

docker build -f Dockerfile.python -t kb-python .
docker tag kb-python:latest <account>.dkr.ecr.<region>.amazonaws.com/kb-python:latest
docker push <account>.dkr.ecr.<region>.amazonaws.com/kb-python:latest
```

3. **创建 ECS 集群和任务定义**（使用 AWS Console 或 CloudFormation）

---

## 方案三：无服务器优化（成本最优）

### 架构调整
- **Embedding**: 使用 API 模式（如 Gemini Embedding API）替代本地模型
- **向量数据库**: 使用 Amazon OpenSearch Serverless 或 Pinecone
- **Java 服务**: 部署到 AWS Lambda + API Gateway（需要代码改造）

### 优势
- 按需付费，无闲置成本
- 自动扩缩容
- 无需管理服务器

### 劣势
- 需要较大代码改造
- 冷启动延迟
- 依赖外部 API

---

## 成本估算（月度）

| 方案 | 配置 | 预估成本 |
|------|------|----------|
| EC2 单机 (GPU) | g4dn.xlarge | ~$380/月 |
| EC2 单机 (CPU) | c6i.2xlarge | ~$250/月 |
| ECS + Fargate | 2vCPU + 8GB | ~$150/月 |
| 无服务器 | Lambda + API | ~$50-100/月 (按量) |

*注：不含数据传输和存储费用*

---

## 安全建议

1. **网络隔离**
   - 将服务部署在私有子网
   - 使用 NAT Gateway 访问外部 API
   - 仅通过 ALB/NLB 暴露 API

2. **密钥管理**
   - 使用 AWS Secrets Manager 存储 API Key
   - 不要在代码中硬编码密钥

3. **访问控制**
   - 添加 API 认证（JWT/API Key）
   - 配置 WAF 防护

4. **日志监控**
   - 启用 CloudWatch Logs
   - 配置告警规则

---

## 项目优化建议（无前端）

### 1. 移除不必要的静态资源配置
当前项目已是纯 API 服务，无需额外优化。

### 2. 添加 API 文档
建议集成 Swagger/OpenAPI：
```xml
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>2.3.0</version>
</dependency>
```

### 3. 添加健康检查端点
用于 ALB/ECS 健康检查：
```java
@GetMapping("/health")
public Map<String, String> health() {
    return Map.of("status", "UP");
}
```

### 4. 生产配置优化
创建 `application-prod.yml`：
```yaml
server:
  port: 8888
  
spring:
  application:
    name: ai-knowledge-base-assistant
    
logging:
  level:
    com.ai.knowledge: INFO
    org.springframework.web: WARN
```

---

## 快速开始命令

```bash
# 1. 构建项目
mvn clean package -DskipTests

# 2. 本地 Docker 测试
docker-compose up -d

# 3. 测试 API
curl http://localhost:8888/health
curl -X POST http://localhost:8888/api/libraries -H "Content-Type: application/json" -d '{"name":"test"}'
```
