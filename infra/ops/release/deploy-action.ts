// This action can request only the root-owned project-dev-deploy unit.
let succeeded = false;
await komodo.execute_server_terminal({
  server: "project-dev-vm",
  terminal: "dev-deploy",
  command: "sh /var/lib/komodo-periphery/request-deploy.sh",
  init: { command: "sh", recreate: "DifferentCommand" },
}, {
  onFinish: (code) => { succeeded = String(code) === "0"; },
});
if (!succeeded) throw new Error("Dev deployment did not confirm success");
