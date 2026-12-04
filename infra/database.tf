# Postgres on RDS, in the private subnets, reachable only from the app's security group.
#
# Two database users:
#   owner          (timesheet_admin) runs migrations. RDS creates its password and keeps it, rotated,
#                  in Secrets Manager; nobody ever sees it.
#   timesheet_app  what the running app connects as: rows only (see V3). Its password is generated here
#                  and written to Secrets Manager without passing through Terraform's state.

resource "aws_db_subnet_group" "main" {
  name        = var.project
  description = "Private subnets for the ${var.project} database"
  subnet_ids  = aws_subnet.private[*].id
}

resource "aws_db_parameter_group" "postgres17" {
  name        = "${var.project}-postgres17"
  family      = "postgres17"
  description = "TLS required"

  # Postgres 17 on RDS already defaults to this; set explicitly so it can't be turned off by accident.
  # apply_method matches what RDS records for it, so plans don't show a change every time.
  parameter {
    name         = "rds.force_ssl"
    value        = "1"
    apply_method = "pending-reboot"
  }
}

resource "aws_db_instance" "main" {
  identifier     = var.project
  engine         = "postgres"
  engine_version = "17"
  instance_class = var.db_instance_class

  db_name                     = "timesheet"
  username                    = "timesheet_admin"
  manage_master_user_password = true

  allocated_storage     = 20
  max_allocated_storage = 50
  storage_type          = "gp3"
  storage_encrypted     = true

  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [aws_security_group.db.id]
  parameter_group_name   = aws_db_parameter_group.postgres17.name
  publicly_accessible    = false
  multi_az               = false

  backup_retention_period    = 7
  backup_window              = "07:00-07:30"         # UTC: 2–2:30 am US Eastern
  maintenance_window         = "sun:07:30-sun:08:30" # right after
  auto_minor_version_upgrade = true
  copy_tags_to_snapshot      = true

  deletion_protection       = var.db_deletion_protection
  skip_final_snapshot       = false
  final_snapshot_identifier = "${var.project}-final"
}

# ---- the app's database user ----------------------------------------------------------------------

# Ephemeral: generated during apply and never written to state. The secret version below is
# write-only, so the value only ever lives in Secrets Manager.
ephemeral "random_password" "app_db" {
  length  = 40
  special = false
}

resource "aws_secretsmanager_secret" "app_db" {
  name                    = "${var.project}/app-db"
  description             = "Password of the timesheet_app database role, used by the running app"
  recovery_window_in_days = 7
}

resource "aws_secretsmanager_secret_version" "app_db" {
  secret_id                = aws_secretsmanager_secret.app_db.id
  secret_string_wo         = ephemeral.random_password.app_db.result
  secret_string_wo_version = var.app_db_password_version
}
