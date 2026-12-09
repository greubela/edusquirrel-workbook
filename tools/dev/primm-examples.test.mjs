import assert from "node:assert/strict";
import { test } from "node:test";
import { examplesPage } from "./primm-examples.mjs";

const index = `<body>
    <script src="src/worksheet.js"></script>
    <!-- Add all worksheets you want to load here -->
    <script src="content/python_intro/01_Einstieg.js"></script>
    <!-- Bootstrap JS -->
    <script src="lib/bootstrap/dist/js/bootstrap.min.js"></script>
</body>`;

test("the examples page loads the example worksheets instead of the course, keeping the rest of the index", () => {
  const page = examplesPage(index, ["01_caesar.js", "03_grades.js"]);
  const scripts = [...page.matchAll(/<script src="([^"]+)"/g)].map(match => match[1]);
  assert.deepEqual(scripts, ["src/worksheet.js", "content/examples/01_caesar.js", "content/examples/03_grades.js",
    "lib/bootstrap/dist/js/bootstrap.min.js"]);
});

test("an index without its marked worksheet list is refused", () => {
  assert.throws(() => examplesPage(index.replace("<!-- Bootstrap JS -->", ""), ["01_caesar.js"]), /worksheet list/);
});
