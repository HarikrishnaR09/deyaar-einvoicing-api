# Deploying the e-invoicing API

This is the runbook for installing `deyaar-oracle-einvoicing-api` on an Oracle Cloud VM in the private network. The test VM `einv-app-test` was deployed this way. Repeat the same steps for production, changing only the values in [Environment values](#environment-values).

The VM has no public IP and no outbound internet. Build artifacts on a laptop, copy them through the bastion, and run the service as the `oracle` user. SSH login is `opc`. `oracle` is not in sudoers, so install and `systemd` work is done as `root`.

The application listens on port **8030**. Callers outside the private network use the environment load balancer. The JDBC driver is the thin driver with the Autonomous Database wallet. Oracle Instant Client is not required.

## Environment values

| | Test | Production |
| --- | --- | --- |
| VM name | `einv-app-test` | set when the VM exists |
| VM private IP | `10.50.51.16` | set when the VM exists |
| Load balancer | `einv-tst-lb` `141.145.146.70` | `einv-prd-lb` `145.241.125.130` |
| Database host | `10.50.51.203` | production private endpoint |
| Database port | `1522` | `1522` |
| TNS alias | `einvtst_high` | production alias |
| Service name | `gd4d01c5ed5180a_einvtst_high.adb.oraclecloud.com` | production service name |
| Schema | `EINV_STG` | production schema |
| Wallet directory on the laptop | `~/Wallet_EINVTST_BAST` | production wallet |
| Public base URL | `http://141.145.146.70` | `http://145.241.125.130` |

Shared access:

| | |
| --- | --- |
| Bastion | `oracle@139.185.41.101` |
| Bastion key on the laptop | `~/deyaar_bastion_oracle_openssh` |
| VM SSH user | `opc` |
| VM key, stored on the bastion | `~/einv-app-test` |
| Service account | `oracle`, group `oinstall` |
| Install root | `/opt/deyaar` |

Confirm the database private endpoint IP in the OCI console before writing `tnsnames.ora`. A wrong address makes every database call hang.

## What gets installed

```text
/opt/deyaar/app/deyaar-oracle-einvoicing-api-1.0.0.jar
/opt/deyaar/config/secrets.env
/opt/deyaar/wallet/cwallet.sso
/opt/deyaar/network/tnsnames.ora
/opt/deyaar/network/sqlnet.ora
/opt/deyaar/uploads/
/opt/deyaar/logs/
/usr/lib/jvm/jdk-25*/
/etc/systemd/system/deyaar-einvoicing.service
```

Leave the 100 GB block volume unmounted. The API, wallet, and logs fit on the 50 GB boot disk. Mount the extra volume later if uploads or logs outgrow the boot disk, then move `/opt/deyaar` and update the paths in the service file.

## 1. Build the jar on the laptop

The build depends on the local `org.marmin:core` snapshot. That artifact is not on the VM, so Maven runs on the laptop.

```bash
cd ~/projects/marmin/uae/deyaar-oracle-einvoicing-api
mvn -DskipTests package
ls -lh target/deyaar-oracle-einvoicing-api-1.0.0.jar
```

## 2. Download Java 25 on the laptop

The VM cannot reach the Oracle Linux repositories. `dnf` on the VM hangs. Download Temurin 25 on the laptop:

```bash
cd /tmp
curl -fL -o temurin25.tar.gz \
  "https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse?project=jdk"
ls -lh temurin25.tar.gz
```

The archive is about 135 MB.

## 3. Copy files through the bastion

`~` is already the home directory. Use `~/deyaar_bastion_oracle_openssh`, not `~//home/hari/...`.

From the laptop to the bastion:

```bash
scp -i ~/deyaar_bastion_oracle_openssh \
  /tmp/temurin25.tar.gz \
  oracle@139.185.41.101:/tmp/

scp -i ~/deyaar_bastion_oracle_openssh \
  ~/projects/marmin/uae/deyaar-oracle-einvoicing-api/target/deyaar-oracle-einvoicing-api-1.0.0.jar \
  oracle@139.185.41.101:/tmp/

scp -i ~/deyaar_bastion_oracle_openssh -r \
  ~/Wallet_EINVTST_BAST \
  oracle@139.185.41.101:/tmp/
```

Log in to the bastion. The VM key is on the bastion, and `10.50.51.16` is reachable only from there.

```bash
ssh -i ~/deyaar_bastion_oracle_openssh oracle@139.185.41.101
```

From the bastion to the VM:

```bash
scp -i ~/einv-app-test /tmp/temurin25.tar.gz opc@10.50.51.16:/tmp/
scp -i ~/einv-app-test /tmp/deyaar-oracle-einvoicing-api-1.0.0.jar opc@10.50.51.16:/tmp/
scp -i ~/einv-app-test -r /tmp/Wallet_EINVTST_BAST opc@10.50.51.16:/tmp/
```

A finished copy prints `100%`.

## 4. Log in to the VM as root

```bash
ssh -i ~/einv-app-test opc@10.50.51.16
sudo su -
```

`id oracle` on the test VM is `uid=1001(oracle) gid=1002(oinstall)`. Use the group from `id oracle` if it differs. `oracle` cannot `sudo`.

## 5. Install Java 25

```bash
mkdir -p /usr/lib/jvm
tar -xzf /tmp/temurin25.tar.gz -C /usr/lib/jvm
ln -sfn /usr/lib/jvm/jdk-25* /usr/lib/jvm/temurin-25
ln -sfn /usr/lib/jvm/temurin-25/bin/java /usr/bin/java
java -version
```

`java -version` must report version 25. Note the real directory name under `/usr/lib/jvm`. The test install was `/usr/lib/jvm/jdk-25.0.5+8`. SELinux labeling in the next section uses that path.

## 6. Lay down the application

Put the files in `/opt/deyaar`. A service running under SELinux `init_t` cannot read `/home/oracle`, even when `oracle` owns the files.

```bash
mkdir -p /opt/deyaar/{app,config,wallet,network,uploads,logs}
cp /tmp/deyaar-oracle-einvoicing-api-1.0.0.jar /opt/deyaar/app/
cp /tmp/Wallet_EINVTST_BAST/cwallet.sso /opt/deyaar/wallet/
cp /tmp/Wallet_EINVTST_BAST/ewallet.p12 /opt/deyaar/wallet/ 2>/dev/null || true
chown -R oracle:oinstall /opt/deyaar
chmod 700 /opt/deyaar/wallet /opt/deyaar/config
rm -rf /tmp/Wallet_EINVTST_BAST
```

Write the network files as `oracle`. The laptop `oracle-network/tnsnames.ora` points at `localhost:15220` because that is the developer SSH tunnel. On the VM the database is the private endpoint.

```bash
su - oracle
```

```bash
cat > /opt/deyaar/network/tnsnames.ora <<'EOF'
einvtst_high = (description=(retry_count=20)(retry_delay=3)(address=(protocol=tcps)(port=1522)(host=10.50.51.203))(connect_data=(service_name=gd4d01c5ed5180a_einvtst_high.adb.oraclecloud.com))(security=(ssl_server_dn_match=no)))
EOF

cat > /opt/deyaar/network/sqlnet.ora <<'EOF'
WALLET_LOCATION = (SOURCE = (METHOD = file) (METHOD_DATA = (DIRECTORY="/opt/deyaar/wallet")))
SSL_SERVER_DN_MATCH = no
EOF
```

Write the secrets as environment variables. Spring maps these names onto the application settings. Paste the values from the laptop file `config/secrets.env`. That file is not part of the jar. Do not commit it.

```bash
cat > /opt/deyaar/config/secrets.env <<'EOF'
DEYAAR_API_KEY=
DEYAAR_UI_API_KEY=
DEYAAR_ORACLE_PASSWORD=
DEYAAR_EINVOICING_API_CLIENT_ID=
DEYAAR_EINVOICING_API_CLIENT_SECRET=
DEYAAR_EINVOICING_API_WEBHOOK_SECRET=
EOF
chmod 600 /opt/deyaar/config/secrets.env
exit
```

For production, set `DEYAAR_EINVOICING_API_BASE_URL` in the service file to the production Marmin API host. The test jar defaults to `https://api-sandbox.ae.marmin.ai`.

## 7. SELinux

The VM runs with SELinux enforcing. Two labels are required.

`/opt/deyaar` must be readable by the service:

```bash
chcon -R -t var_lib_t /opt/deyaar
```

The Temurin `java` binary must be `bin_t`. Without that label, systemd keeps the process in `init_t`, the JVM cannot mark memory executable, and the log says `Failed to mark memory page as executable`. Replace the directory name if the JDK version is different.

```bash
chcon -t bin_t /usr/lib/jvm/jdk-25.0.5+8/bin/java
semanage fcontext -a -t bin_t '/usr/lib/jvm/jdk-25.0.5\+8/bin/java'
restorecon -v /usr/lib/jvm/jdk-25.0.5+8/bin/java
```

`semanage` keeps the label across a later filesystem relabel. `chcon` alone is enough for the current boot.

## 8. systemd service

This Oracle Linux release rejects `StandardOutput=append:`. Sending logs there makes the unit fail with status `209/STDOUT` before Java starts. Leave stdout on the journal.

```bash
tee /etc/systemd/system/deyaar-einvoicing.service >/dev/null <<'EOF'
[Unit]
Description=Deyaar e-invoicing API
After=network-online.target
Wants=network-online.target

[Service]
User=oracle
Group=oinstall
WorkingDirectory=/opt/deyaar/app
Environment=ORACLE_TNS_ADMIN=/opt/deyaar/network
Environment=ORACLE_WALLET=/opt/deyaar/wallet
Environment=ORACLE_TNS_ALIAS=einvtst_high
Environment=ORACLE_USER=EINV_STG
Environment=DEYAAR_PUBLIC_BASE_URL=http://141.145.146.70
Environment=DEYAAR_UPLOAD_FOLDER=/opt/deyaar/uploads
EnvironmentFile=/opt/deyaar/config/secrets.env
ExecStart=/usr/bin/java -jar /opt/deyaar/app/deyaar-oracle-einvoicing-api-1.0.0.jar
SuccessExitStatus=143
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable --now deyaar-einvoicing
sleep 20
systemctl status deyaar-einvoicing --no-pager
ps -eZ | grep java
curl -sS http://127.0.0.1:8030/health
echo
```

A good start shows `active (running)`, SELinux domain `unconfined_service_t`, and `{"status":"ok"}`.

If `firewall-cmd --state` prints `running`, open the application port:

```bash
firewall-cmd --permanent --add-port=8030/tcp
firewall-cmd --reload
```

## 9. Database path

`/health` does not open Oracle. A request that reads data hangs until the driver gives up when port `1522` is blocked. `retry_count=20` in `tnsnames.ora` makes that wait a long time. Test the port first:

```bash
nc -vz -w 5 10.50.51.203 1522
```

`Ncat: Connected` means the path is open. `TIMEOUT` means a security rule is dropping packets. In OCI:

- On the network security group attached to the Autonomous Database private endpoint, allow ingress TCP `1522` from `10.50.51.16/32`.
- On the database subnet security list, allow the same ingress if that list does not already allow it.
- On the VM subnet, egress must allow TCP `1522` to the database IP. The default list already allows all outbound traffic.

Then call an endpoint that reads the database. Use the `deyaar.api-key` value from the config file.

```bash
curl -m 30 -sS -H "X-API-Key: <deyaar.api-key>" \
  http://127.0.0.1:8030/api/masters/legal-entities
```

A JSON list means the wallet, TNS alias, and schema login are working.

`GET /api/documents/submit-pending` returns `405 Method Not Allowed`. That route accepts POST only.

## 10. Load balancer

In the OCI console for the environment load balancer:

- Backend: the VM private IP, port `8030`
- Health check: HTTP `GET /health`, expected status `200`
- Listener: port `80`, forwarding to that backend
- Security list on the VM subnet: allow TCP `8030` from the load balancer subnet only

From a laptop, after the backend is healthy:

```bash
curl -sS http://141.145.146.70/health
curl -sS -H "X-API-Key: <deyaar.api-key>" \
  http://141.145.146.70/api/masters/legal-entities
```

Marmin's purchase-invoice webhook for the test environment is:

`http://141.145.146.70/api/webhooks/marmin`

The VM also needs outbound TCP `443` to the Marmin API host in `deyaar.einvoicing-api.base-url`. If Marmin requires HTTPS for the webhook, add a port `443` listener on the load balancer with a certificate. The application stays on HTTP port `8030`.

Until the load balancer backend is healthy, a laptop can reach the VM through the bastion:

```bash
ssh -i ~/deyaar_bastion_oracle_openssh -L 8030:10.50.51.16:8030 oracle@139.185.41.101
```

```bash
curl -sS http://127.0.0.1:8030/health
```

## Upgrading

Build a new jar on the laptop, copy it to the VM `/tmp` by the same two-hop `scp`, then as `root`:

```bash
systemctl stop deyaar-einvoicing
cp /tmp/deyaar-oracle-einvoicing-api-1.0.0.jar /opt/deyaar/app/
chown oracle:oinstall /opt/deyaar/app/deyaar-oracle-einvoicing-api-1.0.0.jar
chcon -t var_lib_t /opt/deyaar/app/deyaar-oracle-einvoicing-api-1.0.0.jar
systemctl start deyaar-einvoicing
curl -sS http://127.0.0.1:8030/health
```

Config changes are a restart only. Edit `/opt/deyaar/config/secrets.env` as `oracle`, then `systemctl restart deyaar-einvoicing`.

## Troubleshooting

| Symptom | Cause | What to do |
| --- | --- | --- |
| `dnf` never returns | The VM has no route to the yum repositories | Copy the JDK tarball from the laptop |
| `Identity file ... not accessible` | The VM key is on the bastion, or `~` was written twice | `scp` from an SSH session on the bastion, with `-i ~/einv-app-test` |
| status `209/STDOUT` | `StandardOutput=append:` is not supported | Remove both `StandardOutput` and `StandardError` lines and `daemon-reload` |
| `Unable to access jarfile` | The jar is missing, or it is under `/home/oracle` | `ls` the path. Keep the install under `/opt/deyaar` labeled `var_lib_t` |
| `Failed to mark memory page as executable` and AVC `execmem` for `init_t` | The JDK binary is not `bin_t` | `chcon -t bin_t` on `bin/java`, then start again. `ps -eZ` should show `unconfined_service_t` |
| `curl` to a data endpoint never returns | Packets to the database are dropped | `nc -vz -w 5 <db-ip> 1522`. Open TCP `1522` from the VM to the private endpoint |
| `405` on `/api/documents/submit-pending` | That route is POST | Use `POST`, or `GET /api/masters/legal-entities` to test the database |

Logs for the running service:

```bash
journalctl -u deyaar-einvoicing -n 80 --no-pager
```
