import potGenerator from 'youtube-po-token-generator';
const generate = potGenerator.generate || potGenerator.default || potGenerator;
console.log('generating poToken…');
const session = await generate();
console.log('poToken generated:', !!(session && session.poToken), 'visitorData len:', (session && session.visitorData || '').length, 'poToken len:', (session && session.poToken || '').length);
process.exit(0);
