import { Module } from '@nestjs/common';
import { PrismaService } from 'src/prisma.service';
import { TimetableController } from './timetable.controller';
import { TimetableService } from './timetable.service';
import { HolidayCalendar } from './holiday-calendar';

@Module({
  controllers: [TimetableController],
  providers: [TimetableService, PrismaService, HolidayCalendar],
})
export class TimetableModule {}
