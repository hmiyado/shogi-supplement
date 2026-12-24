import unittest
from unittest.mock import Mock, patch

from compare_drill_nodes import configure_micro, profile_engine


class MicroProtocolTest(unittest.TestCase):
    def setUp(self):
        self.engine = Mock()
        self.capabilities = ['option name EvalType type combo var tsuyoura_micro']
        self.engine.until.return_value = [
            'info string active evaluator Tsuyoura-ou 11 micro',
            'info string loaded Tsuyoura-ou 11 micro from /eval dir',
            'info string FV_SCALE 24', 'readyok',
        ]

    def test_load_before_scale_and_disable_book(self):
        configure_micro(self.engine, self.capabilities, '/eval dir', 24)
        commands = [call.args[0] for call in self.engine.send.call_args_list]
        self.assertEqual(commands[:3], ['setoption name EvalType value tsuyoura_micro',
                                        'setoption name EvalDir value /eval dir',
                                        'setoption name FV_SCALE value 24'])
        self.assertIn('setoption name OwnBook value false', commands)
        self.assertEqual(commands[-1], 'isready')

    def test_ready_alone_is_insufficient(self):
        self.engine.until.return_value = ['readyok']
        with self.assertRaises(RuntimeError):
            configure_micro(self.engine, self.capabilities, '/eval dir', 24)

    def test_wrong_scale_is_rejected(self):
        with self.assertRaises(RuntimeError):
            configure_micro(self.engine, self.capabilities, '/eval dir', 20)

    def test_wrong_binary_is_rejected_before_setup(self):
        with self.assertRaises(ValueError):
            configure_micro(self.engine, ['usiok'], '/eval dir', 24)
        self.engine.send.assert_not_called()

    @patch('compare_drill_nodes.Engine')
    def test_legacy_profile(self, engine):
        profile_engine(dict(binary='hao', evaluation='/eval', fv_scale=20))
        self.assertIsNone(engine.call_args.kwargs['micro_scale'])
        engine.return_value.send.assert_called_once_with('setoption name FV_SCALE value 20')
