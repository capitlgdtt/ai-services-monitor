"""Regression checks for delayed artifact indexing."""
import unittest
from unittest.mock import patch, MagicMock
import actions_state

class Checkpoints(unittest.TestCase):
    def test_keeps_previous_artifacts_when_current_is_not_indexed(self):
        previous=[{"id":i,"name":str(i),"expired":False} for i in (3,2,1)]
        with patch.object(actions_state,"artifacts",return_value=previous), patch.object(actions_state.time,"sleep"), patch.object(actions_state,"api") as api:
            actions_state.prune("new")
            api.assert_not_called()

    def test_prunes_only_after_current_becomes_visible(self):
        current={"id":4,"name":"new","expired":False}
        previous=[{"id":i,"name":str(i),"expired":False} for i in (3,2,1)]
        with patch.object(actions_state,"artifacts",side_effect=[previous,[current,*previous]]), patch.object(actions_state.time,"sleep") as sleep, patch.object(actions_state,"api",return_value=MagicMock()) as api:
            actions_state.prune("new")
            sleep.assert_called_once_with(5)
            self.assertEqual([("/actions/artifacts/2","DELETE"),("/actions/artifacts/1","DELETE")],
                             [call.args for call in api.call_args_list])

if __name__=="__main__":
    unittest.main()
