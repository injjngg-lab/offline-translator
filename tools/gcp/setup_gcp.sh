#!/usr/bin/env bash
# 一次性在谷歌云 Cloud Shell 里运行：建 GitHub→谷歌云 免密钥登录通道 + 花费断路器。
# 用法：bash setup_gcp.sh <项目ID> <结算账号ID> <允许的总花费上限，账户币种> [仓库 owner/name]
# 只做三件事：
#  1) 服务账号 gh-test-vm：只有“开/删虚拟机”权限（compute.instanceAdmin.v1），不生成任何密钥文件；
#  2) 工作负载身份池 github：只认指定仓库发出的 GitHub OIDC 令牌，才能扮演 gh-test-vm；
#  3) 预算 gh-tests（整个结算账号，不只这一个项目——赠金是大家共用的；不扣赠金、按原价算）→ 发到 Pub/Sub → 函数 gh-killswitch：
#     花费 ≥ 上限的 95% 时删掉项目里所有虚拟机和磁盘，并在项目元数据写 gh-spend-ok=0（工作流见到就不再开机）。
set -euo pipefail
P=$1; BA=$2; CAP=$3; R=${4:-injjngg-lab/offline-translator}
gcloud config set project "$P" >/dev/null
gcloud services enable iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com compute.googleapis.com \
  billingbudgets.googleapis.com pubsub.googleapis.com cloudfunctions.googleapis.com cloudbuild.googleapis.com \
  run.googleapis.com artifactregistry.googleapis.com eventarc.googleapis.com cloudresourcemanager.googleapis.com
N=$(gcloud projects describe "$P" --format='value(projectNumber)')
SA=gh-test-vm@$P.iam.gserviceaccount.com
gcloud iam service-accounts describe "$SA" >/dev/null 2>&1 || gcloud iam service-accounts create gh-test-vm --display-name="GitHub 测试临时机器"
gcloud projects add-iam-policy-binding "$P" --member="serviceAccount:$SA" --role=roles/compute.instanceAdmin.v1 --condition=None >/dev/null
gcloud iam workload-identity-pools describe github --location=global >/dev/null 2>&1 || \
  gcloud iam workload-identity-pools create github --location=global --display-name="GitHub Actions"
gcloud iam workload-identity-pools providers describe github-oidc --location=global --workload-identity-pool=github >/dev/null 2>&1 || \
  gcloud iam workload-identity-pools providers create-oidc github-oidc --location=global --workload-identity-pool=github \
    --issuer-uri=https://token.actions.githubusercontent.com \
    --attribute-mapping=google.subject=assertion.sub,attribute.repository=assertion.repository \
    --attribute-condition="assertion.repository=='$R'"
gcloud iam service-accounts add-iam-policy-binding "$SA" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$N/locations/global/workloadIdentityPools/github/attribute.repository/$R" >/dev/null
gcloud compute firewall-rules describe gh-ssh >/dev/null 2>&1 || \
  gcloud compute firewall-rules create gh-ssh --network=default --allow=tcp:22 --target-tags=gh-runner --source-ranges=0.0.0.0/0
gcloud compute project-info add-metadata --metadata=gh-spend-ok=1,gh-spend-cap="$CAP"

# 断路器
gcloud pubsub topics describe gh-budget >/dev/null 2>&1 || gcloud pubsub topics create gh-budget
KS=gh-killswitch@$P.iam.gserviceaccount.com
gcloud iam service-accounts describe "$KS" >/dev/null 2>&1 || gcloud iam service-accounts create gh-killswitch --display-name="花费断路器"
gcloud projects add-iam-policy-binding "$P" --member="serviceAccount:$KS" --role=roles/compute.instanceAdmin.v1 --condition=None >/dev/null
# 写项目元数据还要求能“使用”项目默认计算服务账号，缺了会 403（12-25 查出）；只授这一个账号，不授整个项目
gcloud iam service-accounts add-iam-policy-binding "$N-compute@developer.gserviceaccount.com" \
  --member="serviceAccount:$KS" --role=roles/iam.serviceAccountUser >/dev/null
# gen2 函数的构建用默认计算服务账号，新项目要给它构建权限
gcloud projects add-iam-policy-binding "$P" --member="serviceAccount:$N-compute@developer.gserviceaccount.com" --role=roles/cloudbuild.builds.builder --condition=None >/dev/null || true
D=$(dirname "$0")/killswitch
gcloud functions deploy gh-killswitch --gen2 --region=us-central1 --runtime=python312 --source="$D" \
  --entry-point=on_budget --trigger-topic=gh-budget --service-account="$KS" --memory=256Mi --max-instances=1 \
  --set-env-vars=PROJECT="$P",TRIP_RATIO=0.95 --quiet
# 触发器用 gh-killswitch 的身份调函数，要给它调用权；漏了这句时账单通知全被拒（403），断路器形同虚设（12-24 查出）
gcloud run services add-iam-policy-binding gh-killswitch --region=us-central1 \
  --member="serviceAccount:$KS" --role=roles/run.invoker >/dev/null
gcloud billing budgets list --billing-account="$BA" --format='value(displayName)' | grep -qx gh-tests || \
  gcloud billing budgets create --billing-account="$BA" --display-name=gh-tests \
    --budget-amount="$CAP" --credit-types-treatment=exclude-all-credits \
    --start-date=2026-10-26 --end-date=2027-01-31 --threshold-rule=percent=0.5 --threshold-rule=percent=0.8 --threshold-rule=percent=1.0 \
    --notifications-rule-pubsub-topic="projects/$P/topics/gh-budget"
echo "WIF_PROVIDER=projects/$N/locations/global/workloadIdentityPools/github/providers/github-oidc"
echo "SA=$SA"
echo OK
