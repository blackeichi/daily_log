import { Body, Controller, Get, Put, Req, UseGuards } from '@nestjs/common';
import { JwtAuthGuard } from 'src/guards/jwt.guard';
import type { AuthenticatedRequest } from 'src/common/interfaces/request.interface';
import { TimetableService } from './timetable.service';

@Controller('timetable')
@UseGuards(JwtAuthGuard)
export class TimetableController {
  constructor(private readonly timetableService: TimetableService) {}

  @Get()
  get(@Req() req: AuthenticatedRequest) {
    return this.timetableService.get(req.user.sub);
  }

  @Put()
  save(
    @Req() req: AuthenticatedRequest,
    @Body() body: { entries: unknown; expectedRevision: unknown; holidayEntries?: unknown; holidayOverrides?: unknown },
  ) {
    return this.timetableService.save(
      req.user.sub,
      body?.entries,
      body?.expectedRevision,
      body?.holidayEntries,
      body?.holidayOverrides,
    );
  }
}
