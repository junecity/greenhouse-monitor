#!/usr/bin/env bash
# Existing isolated application stack ONLY. No implicit deployment or bootstrap updates.
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:?choose prepare, execute or verify}
profile=${AWS_PROFILE:?set AWS_PROFILE}
region=${AWS_REGION:?set AWS_REGION}
env_name=${PRIVACY_ENV:?set PRIVACY_ENV}
stack="greenhouse-monitor-$env_name"
aws_cli() { aws --profile "$profile" --region "$region" --no-cli-pager "$@"; }
verify() {
    python3 scripts/check-deletion-links.py --stack "$stack" --environment "$env_name" --region "$region" --profile "$profile"
}
if [[ $mode == verify ]]; then
    verify
    exit
fi
[[ "$env_name" == stg && "${ISOLATED_SYNTHETIC_ONLY:-}" == yes ]] || {
    echo "Release helper requires approved, isolated stg with synthetic accounts." >&2
    exit 1
}
role=${PRIVACY_EXECUTION_ROLE:?approved dedicated execution role required}
stack_id=$(aws_cli cloudformation describe-stacks --stack-name "$stack" --query 'Stacks[0].StackId' --output text)
[[ $(aws_cli cloudformation describe-stacks --stack-name "$stack_id" --query 'Stacks[0].RoleARN' --output text) == "$role" ]]
case "$mode" in
prepare)
    PRIVACY_SUPPORT=${PRIVACY_SUPPORT:-andre@junecity.studio}
    : "${PRIVACY_ARTIFACT_BUCKET:?private artifact bucket required}"
    sam validate --lint --template-file infrastructure/template.yaml --region "$region"
    sam build --template-file infrastructure/template.yaml
    # Preserve every existing parameter, including private overrides.
    sam package --template-file .aws-sam/build/template.yaml --s3-bucket "$PRIVACY_ARTIFACT_BUCKET" \
        --s3-prefix "$stack/privacy" --region "$region" --profile "$profile" \
        --output-template-file .aws-sam/privacy-packaged.yaml
    sam deploy --template-file .aws-sam/privacy-packaged.yaml --stack-name "$stack" \
        --s3-bucket "$PRIVACY_ARTIFACT_BUCKET" --s3-prefix "$stack/privacy" \
        --profile "$profile" --region "$region" --role-arn "$role" --capabilities CAPABILITY_IAM \
        --parameter-overrides "EnvironmentName=$env_name" "PrivacySupportEmail=$PRIVACY_SUPPORT" \
        --no-execute-changeset
    ;;
execute)
    id=${2:?provide the reviewed change-set ARN}
    [[ $(aws_cli cloudformation describe-change-set --change-set-name "$id" --stack-name "$stack_id" \
        --query 'StackId' --output text) == "$stack_id" ]]
    aws_cli cloudformation execute-change-set --stack-name "$stack_id" --change-set-name "$id"
    aws_cli cloudformation wait stack-update-complete --stack-name "$stack_id"
    verify
    ;;
*) exit 2 ;;
esac
