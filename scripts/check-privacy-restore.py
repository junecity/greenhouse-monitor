"""Read-only release gate. Use against the original ledger, never the restored copy."""
import argparse
import time
import boto3
from boto3.dynamodb.conditions import Key


def check(ledger, restored_at, now):
    if not now - 35 * 86400 <= restored_at < now:
        raise ValueError("Outside the supported PITR window")
    for partition in ("QUEUE", "RESTORE"):
        args = {"KeyConditionExpression": Key("pk").eq(partition), "ConsistentRead": True}
        while True:
            result = ledger.query(**args)
            for record in result["Items"]:
                if partition == "QUEUE" or int(record["completedAt"]) >= restored_at:
                    raise RuntimeError("Keep the restore isolated. Reconcile outstanding deletions first.")
            if not result.get("LastEvaluatedKey"):
                break
            args["ExclusiveStartKey"] = result["LastEvaluatedKey"]


if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    cli.add_argument("--environment", required=True)
    cli.add_argument("--restored-at", required=True, type=int, help="actual UTC recovery point in epoch seconds")
    args = cli.parse_args()
    table = boto3.resource("dynamodb").Table("greenhouse-monitor-" + args.environment + "-privacy")
    if table.table_status != "ACTIVE" or table.creation_date_time.timestamp() > args.restored_at:
        raise RuntimeError("Missing continuous ledger coverage. Keep recovery offline.")
    check(table, args.restored_at, int(time.time()))
    print("Deletion ledger check passed. Review pending approvals and identity fences before reconnecting.")
