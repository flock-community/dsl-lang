import type { SidebarsConfig } from "@docusaurus/plugin-content-docs";

const sidebars: SidebarsConfig = {
  docsSidebar: [
    "intro",
    "getting-started",
    "language",
    {
      type: "category",
      label: "Schemas",
      link: { type: "doc", id: "schemas/index" },
      items: ["schemas/arguments", "schemas/lookup"],
    },
    "server/index",
    {
      type: "category",
      label: "Editors",
      link: { type: "doc", id: "editors/index" },
      items: [
        "editors/vscode",
        "editors/intellij",
        "editors/neovim",
        "editors/orca",
        "editors/other",
      ],
    },
    {
      type: "category",
      label: "Libraries",
      link: { type: "doc", id: "libraries/index" },
      items: ["libraries/java", "libraries/npm"],
    },
    {
      type: "category",
      label: "Contributing",
      link: { type: "doc", id: "contributing/index" },
      items: [
        "contributing/tests",
        "contributing/releasing",
        "contributing/site",
      ],
    },
  ],
};

export default sidebars;
