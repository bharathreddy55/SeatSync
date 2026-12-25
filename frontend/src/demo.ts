export const demoEvents = [
  {
    id: 1,
    title: 'Harbor Lights Concert',
    category: 'Concerts',
    venue: { name: 'Pier 7 Pavilion', location: 'Seattle, WA', capacity: 48 },
    date: '2027-06-19',
    time: '02:00',
    description: 'An open-air evening of indie music on the waterfront.',
    status: 'ACTIVE',
  },
  {
    id: 2,
    title: 'Metro Cup Final',
    category: 'Sports',
    venue: { name: 'Union Court', location: 'Portland, OR', capacity: 48 },
    date: '2027-07-10',
    time: '23:30',
    description: 'Two city rivals meet for the final game of the summer basketball series.',
    status: 'ACTIVE',
  },
  {
    id: 3,
    title: 'Midnight Film Festival',
    category: 'Theater',
    venue: { name: 'The Lantern Theater', location: 'San Francisco, CA', capacity: 48 },
    date: '2027-08-14',
    time: '04:00',
    description: 'A late-night screening of independent short films and a director Q&A.',
    status: 'ACTIVE',
  },
];

export function getDemoSeats(eventId: number) {
  return Array.from({ length: 48 }, (_, index) => {
    const row = Math.floor(index / 12);
    return {
      id: eventId * 100 + index + 1,
      eventId,
      seatNumber: `${'ABCD'[row]}${(index % 12) + 1}`,
      price: [65, 55, 45, 35][row],
      status: [4, 5, 19, 28, 38].includes(index) ? 'BOOKED' as const
        : [13, 14, 33].includes(index) ? 'HELD' as const : 'AVAILABLE' as const,
    };
  });
}

export const demoHoldMs = 5 * 60 * 1000;
