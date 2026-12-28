"""Add only the four read-only links to the current dedicated SAM template."""
import json
from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
template = json.load(open(sys.argv[1]))["TemplateBody"]
resources = template["Resources"]
assert resources["Api"]["Type"] == "AWS::Serverless::HttpApi"
base = template["Outputs"]["ApiUrl"]["Value"]
source = (root / "backend/src/deletion_pages.py").read_text()
additions = {
    "PublicHelpFunction": {"Type": "AWS::Lambda::Function", "Properties": {
        "FunctionName": {"Fn::Sub":"greenhouse-monitor-${EnvironmentName}-public-help"},
        "Code":{"ZipFile": source}, "Handler":"index.handler", "Runtime":"python3.13",
        "MemorySize":128, "Timeout":5, "Environment":{"Variables":{"PUBLIC_BASE":base}},
        "Role":{"Fn::GetAtt":["PublicHelpRole","Arn"]}}},
    "PublicHelpRole": {"Type":"AWS::IAM::Role","Properties":{"AssumeRolePolicyDocument":{
        "Version":"2012-10-17","Statement":[{"Effect":"Allow","Action":"sts:AssumeRole",
        "Principal":{"Service":"lambda.amazonaws.com"}}]}}},
    "PublicHelpIntegration":{"Type":"AWS::ApiGatewayV2::Integration","Properties":{
        "ApiId":{"Ref":"Api"},"IntegrationType":"AWS_PROXY","PayloadFormatVersion":"2.0",
        "IntegrationUri":{"Fn::GetAtt":["PublicHelpFunction","Arn"]}}}
}
for key, path in (("DeleteAccount","delete-account"),("DeleteData","delete-data"),("PrivacyPolicy","privacy-policy"),("TermsOfService","terms-of-service")):
    additions[key+"Invoke"] = {"Type":"AWS::Lambda::Permission", "Properties":{
        "FunctionName":{"Ref":"PublicHelpFunction"},"Action":"lambda:InvokeFunction",
        "Principal":"apigateway.amazonaws.com","SourceArn":{"Fn::Sub":
        "arn:${AWS::Partition}:execute-api:${AWS::Region}:${AWS::AccountId}:${Api}/${EnvironmentName}/GET/"+path}}}
    additions[key+"PublicPage"] = {"Type":"AWS::ApiGatewayV2::Route","Properties":{
        "ApiId":{"Ref":"Api"},"RouteKey":"GET /"+path,"AuthorizationType":"NONE",
        "Target":{"Fn::Sub":"integrations/${PublicHelpIntegration}"}}}
    template["Outputs"][key+"Url"] = {"Value":{"Fn::Join":["",[base,"/"+path]]}}
resources.update(additions)
Path(sys.argv[2]).write_text(json.dumps(template,separators=(",",":")))
