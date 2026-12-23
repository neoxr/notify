module.exports = {
   apps: [
      {
         name: "notify-chat",
         script: "npm",
         args: "start",
         interpreter: "none",
         env: {
            NODE_ENV: "production"
         }
      }
   ]
}