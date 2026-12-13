#!/usr/bin/env python3
"""Check NTM motion smoothing preserves events and valid rotations."""
import tempfile
import unittest
from pathlib import Path
import shutil
import numpy as np
from smooth_ntm_motions import soften, smooth
from malib.glbedit import Glb


class MotionSmoothing(unittest.TestCase):
    def test_softens_changes_but_keeps_locked_keys_and_endpoints(self):
        values = np.array([[max(0, i - 5), 0, 0] for i in range(11)], dtype=float)
        locked = np.zeros(11, dtype=bool)
        result = soften(values, locked)
        self.assertGreater(result[5, 0], 0)
        self.assertLess(result[5, 0], 1)
        np.testing.assert_array_equal(result[[0, -1]], values[[0, -1]])
        locked[5] = True
        np.testing.assert_array_equal(soften(values, locked)[3:8], values[3:8])

    def test_quaternion_signs_stay_normalized(self):
        values = np.array([[0, 0, 0, (-1)**i] for i in range(11)], dtype=float)
        result = soften(values, np.zeros(11, dtype=bool), rotation=True)
        np.testing.assert_allclose(np.linalg.norm(result, axis=1), 1)

    def test_export_can_only_be_smoothed_once(self):
        source = Path(__file__).resolve().parents[1] / 'src/main/resources/mineassault_packs/wfntm_guns/assets/wfntm/models/motions/g3/reload_tactical.glb'
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / source.name
            shutil.copy2(source, target)
            model = Glb(target)
            model.doc['asset'].get('extras', {}).pop('wfntmMotionSmoothing', None)
            target.write_bytes(model.encode())
            self.assertTrue(smooth(target, [1.54]))
            self.assertFalse(smooth(target, [1.54]))


if __name__ == '__main__':
    unittest.main()
