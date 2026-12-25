import json
import os
import subprocess
import unittest
from pathlib import Path
from unittest.mock import patch

import roboyggdrasil as sdk


class SdkTest(unittest.TestCase):
    @patch.dict(os.environ, {"JAVA_HOME": "", "PATH": ""})
    def test_runtime_missing(self):
        with self.assertRaisesRegex(sdk.JobError, "RUNTIME_MISSING"):
            sdk.compare("a", "b")

    @patch("roboyggdrasil._command", return_value=["java", "-jar", "app.jar"])
    def test_space_and_failure(self, _):
        def invoke(command, **kwargs):
            request = json.loads(Path(command[3]).read_text())
            self.assertEqual(request["sourceDirectory"], "Push T")
            self.assertEqual(command[4:], ["local", "v 1"])
            return subprocess.CompletedProcess(command, 0, '{"status":"imported","manifest":"run 1/m.json"}', "")

        with patch("subprocess.run", side_effect=invoke):
            self.assertEqual(sdk.import_dataset("Push T", "m.json", source="local", revision="v 1"), Path("run 1/m.json"))
        with patch("subprocess.run", return_value=subprocess.CompletedProcess([], 1, "", "JVM unavailable")):
            with self.assertRaisesRegex(sdk.JobError, "JVM unavailable"):
                sdk.compare("a", "b")
        with self.assertRaisesRegex(sdk.JobError, "OUTPUT_CONFLICT"):
            sdk._response('{"status":"failed","code":"OUTPUT_CONFLICT","message":"目录冲突"}', 2)
