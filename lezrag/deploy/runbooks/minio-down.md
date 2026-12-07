# MinIO is not answering (container 200)

An example runbook: you write it, and Lezrag follows it and may only propose changes to it.

1. Check the service: `container_failed_units` for container 200, then `container_logs` with the `minio` unit.
2. If `Exec format error` appears or `/usr/local/bin/minio` is empty, the binary is damaged and must be downloaded
   again by hand. Lezrag can't do that, so tell the server's owner.
3. If the service has only stopped: restart container 200 with `reboot_container` after the owner approves in the
   chat (an automatic snapshot is taken first).
4. Then check with `check_services` that port 9000 answers.
