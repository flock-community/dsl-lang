// Downloads VS Code, starts it with this extension and runs test/suite.js in it: npm test
const path = require('node:path')
const { runTests } = require('@vscode/test-electron')

runTests({
  extensionDevelopmentPath: path.resolve(__dirname, '..'),
  extensionTestsPath: path.resolve(__dirname, 'suite.js'),
  launchArgs: ['--disable-extensions', '--disable-workspace-trust', ...process.argv.slice(2)],
}).catch((error) => {
  console.error(error)
  process.exit(1)
})
