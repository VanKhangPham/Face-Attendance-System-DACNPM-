import tempfile
import unittest

from evaluate_pipeline import load_trials, metrics
from validation_log import ValidationLog


class MetricsTests(unittest.TestCase):
    def test_rates_come_from_recorded_trials(self):
        with tempfile.TemporaryDirectory() as directory:
            def trials(expected, rows):
                log = ValidationLog(directory, 's1', 'validation', expected, 0.5, 0.05)
                for candidate, cosine, runner_up in rows:
                    log.record(candidate=candidate, cosine=cosine, runner_up_cosine=runner_up, status='evaluated')
                log.record(status='no_face')
                log.close()
            # Correct, too low, wrong student, ambiguous.
            trials('A', [('A', 0.8, 0.1), ('A', 0.4, 0.1), ('B', 0.7, 0.2), ('A', 0.6, 0.58)])
            trials('Unknown', [('A', 0.55, ''), ('B', 0.2, '')])
            result = metrics(load_trials(directory, 'validation'), 0.5)
            self.assertEqual((result['students'], result['strangers'], result['skipped']), (4, 2, 2))
            self.assertEqual((result['far'], result['frr'], result['wrong']), (0.5, 0.5, 0.25))
            self.assertEqual(metrics(load_trials(directory, 'validation'), 0.6)['far'], 0)
            empty = metrics(load_trials(directory, 'test'), 0.5)
            self.assertIsNone(empty['far'])


if __name__ == '__main__':
    unittest.main()
