import {
  CHAT_ROOM_UNAVAILABLE_MESSAGE,
  ChatMessage,
  ErrorFrame,
  HistoryFrame,
  OnlineUsersFrame,
  PresenceFrame,
  ServerMessageFrame,
  isChatMessage,
  isErrorFrame,
  isHistoryFrame,
  isOnlineUsersFrame,
  isPresenceFrame,
  isServerMessageFrame,
  isValidChatRoomId,
  parseServerFrame,
  readFrameType,
} from './chat.models';

const message: ChatMessage = {
  id: 'm1',
  roomId: 'o42a1d3',
  senderId: '2',
  content: 'Hello',
  sentAt: '2026-12-18T14:03:22.123Z',
};

describe('chat models', () => {
  it('exposes the room unavailable message', () => {
    expect(CHAT_ROOM_UNAVAILABLE_MESSAGE).toBe('Chat room is no longer available');
  });

  describe('isValidChatRoomId', () => {
    it.each(['o42a1d3', 'dispatch_1', 'room-name', 'A'.repeat(64)])(
      'accepts valid room id %s',
      (roomId) => {
        expect(isValidChatRoomId(roomId)).toBe(true);
      },
    );

    it.each(['', 'bad room', 'room!', 'a/b', 'A'.repeat(65)])(
      'rejects invalid room id %j',
      (roomId) => {
        expect(isValidChatRoomId(roomId)).toBe(false);
      },
    );
  });

  describe('frame type guards', () => {
    it('validates ChatMessage fields', () => {
      expect(isChatMessage(message)).toBe(true);
      expect(isChatMessage({ ...message, id: '' })).toBe(false);
      expect(isChatMessage({ ...message, senderId: '' })).toBe(false);
      expect(isChatMessage({ ...message, sentAt: '' })).toBe(false);
      expect(isChatMessage({ ...message, content: 42 })).toBe(false);
      expect(isChatMessage(null)).toBe(false);
      expect(isChatMessage([])).toBe(false);
    });

    it('validates each server frame shape', () => {
      const online: OnlineUsersFrame = { type: 'ONLINE_USERS', userIds: ['1', '2'] };
      const history: HistoryFrame = { type: 'HISTORY', messages: [message] };
      const live: ServerMessageFrame = { type: 'MESSAGE', message };
      const presence: PresenceFrame = { type: 'PRESENCE', event: 'ONLINE', userId: '2' };
      const error: ErrorFrame = { type: 'ERROR', code: '4003', message: 'Too long' };

      expect(isOnlineUsersFrame(online)).toBe(true);
      expect(isHistoryFrame(history)).toBe(true);
      expect(isServerMessageFrame(live)).toBe(true);
      expect(isPresenceFrame(presence)).toBe(true);
      expect(isErrorFrame(error)).toBe(true);

      expect(isOnlineUsersFrame({ type: 'ONLINE_USERS', userIds: ['1', 2] })).toBe(false);
      expect(isHistoryFrame({ type: 'HISTORY', messages: [{ id: 'bad' }] })).toBe(false);
      expect(isServerMessageFrame({ type: 'MESSAGE', message: { ...message, id: 1 } })).toBe(false);
      expect(isPresenceFrame({ type: 'PRESENCE', event: 'AWAY', userId: '2' })).toBe(false);
      expect(isPresenceFrame({ type: 'PRESENCE', event: 'ONLINE', userId: 2 })).toBe(false);
      expect(isErrorFrame({ type: 'ERROR', code: 4003, message: 'Too long' })).toBe(false);
      expect(isErrorFrame({ type: 'ERROR', code: '4003' })).toBe(false);
    });
  });

  describe('parseServerFrame', () => {
    it('parses every server frame type', () => {
      const frames = [
        { type: 'ONLINE_USERS', userIds: ['1'] },
        { type: 'HISTORY', messages: [message] },
        { type: 'MESSAGE', message },
        { type: 'PRESENCE', event: 'OFFLINE', userId: '2' },
        { type: 'ERROR', code: '5000', message: 'Message could not be sent' },
      ];
      expect(frames.map((frame) => parseServerFrame(JSON.stringify(frame)))).toEqual(frames);
    });

    it('ignores unknown frame types', () => {
      expect(parseServerFrame(JSON.stringify({ type: 'TYPING', userId: '2' }))).toBeNull();
      expect(parseServerFrame(JSON.stringify({ type: 'PONG' }))).toBeNull();
      expect(parseServerFrame(JSON.stringify({ noType: true }))).toBeNull();
    });

    it('ignores malformed JSON and malformed frames', () => {
      expect(parseServerFrame('{not json')).toBeNull();
      expect(parseServerFrame('null')).toBeNull();
      expect(parseServerFrame('[]')).toBeNull();
      expect(parseServerFrame(JSON.stringify({ type: 'MESSAGE', message: null }))).toBeNull();
      expect(
        parseServerFrame(JSON.stringify({ type: 'HISTORY', messages: [{ id: 'x' }] })),
      ).toBeNull();
      expect(parseServerFrame(JSON.stringify({ type: 'ONLINE_USERS' }))).toBeNull();
    });
  });

  describe('readFrameType', () => {
    it('returns the frame type without exposing the rest of the payload', () => {
      expect(readFrameType(JSON.stringify({ type: 'TYPING', content: 'secret' }))).toBe('TYPING');
      expect(readFrameType(JSON.stringify({ type: 'ERROR' }))).toBe('ERROR');
      expect(readFrameType(JSON.stringify({ type: 7 }))).toBeNull();
      expect(readFrameType('{not json')).toBeNull();
    });
  });
});
