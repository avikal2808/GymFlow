import { Zap } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { BottomSheet } from './BottomSheet';

interface UpgradeLimitModalProps {
  open: boolean;
  onClose: () => void;
  message?: string;
}

export function UpgradeLimitModal({ open, onClose, message }: UpgradeLimitModalProps) {
  const navigate = useNavigate();

  return (
    <BottomSheet
      open={open}
      title="Member Limit Reached"
      subtitle="Starter plan cap: 100 active members"
      onClose={onClose}
    >
      <div className="banner-warning">
        <p className="t-body-md" style={{ margin: 0 }}>
          {message ||
            'Your gym has reached its active member limit. Archive inactive members or upgrade to Pro (200 members • ₹599/mo).'}
        </p>
      </div>

      <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => {
            onClose();
            navigate('/settings');
          }}
        >
          <Zap size={16} />
          <span>View Upgrade Options in Settings</span>
        </button>
        <button type="button" className="btn btn-outline" onClick={onClose}>
          Close
        </button>
      </div>
    </BottomSheet>
  );
}
